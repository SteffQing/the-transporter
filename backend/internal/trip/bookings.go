package trip

import (
	"context"
	"crypto/rand"
	"crypto/subtle"
	"errors"
	"fmt"
	"log/slog"
	"math/big"
	"net/http"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"

	"github.com/steffqing/the-transporter/backend/internal/activity"
	"github.com/steffqing/the-transporter/backend/internal/payment"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/pricing"
	"github.com/steffqing/the-transporter/backend/internal/restrict"
)

// Booking flow (the order is shown to passengers before they commit):
//   request -> driver approves -> passenger transfers to the booking's own
//   account within the window -> the bank's webhook confirms it
// Not paid in time: the seat is released. Driver doesn't answer before the
// trip leaves: the request expires.

// RequestInput is a request for seats on a stretch of a trip: from BoardM to
// AlightM, positions in metres along the trip's route (the board/alight
// distances that search results return). BoardName/AlightName are what the
// passenger calls those places ("Zariagi", "Lapai").
type RequestInput struct {
	BoardM     int    `json:"board_m"`
	AlightM    int    `json:"alight_m"`
	BoardName  string `json:"board_name"`
	AlightName string `json:"alight_name"`
	Seats      int    `json:"seats"`
}

const maxPointNameLen = 80

// newBookingRequest validates a request against the trip's route and builds
// the pending booking: the fare for the stretch, and the snapshots of where
// and when the passenger boards and gets off.
func (s *Service) newBookingRequest(t *Trip, passengerID string, in RequestInput) (Booking, error) {
	if err := checkSeatsAsked(t, in.Seats); err != nil {
		return Booking{}, err
	}
	if in.BoardM < 0 || in.AlightM > t.TotalDistanceM || in.BoardM >= in.AlightM {
		return Booking{}, httpx.BadRequest("pick a pickup point before your drop-off point")
	}
	if t.route == nil {
		return Booking{}, httpx.Conflict("this trip can't take bookings right now")
	}
	boardName, alightName := strings.TrimSpace(in.BoardName), strings.TrimSpace(in.AlightName)
	if boardName == "" {
		boardName = "Pick-up"
	}
	if alightName == "" {
		alightName = "Drop-off"
	}
	if len([]rune(boardName)) > maxPointNameLen || len([]rune(alightName)) > maxPointNameLen {
		return Booking{}, httpx.BadRequest("place names can be at most 80 characters")
	}
	amount := pricing.SegmentFare(t.ContributionKobo, in.AlightM-in.BoardM, t.TotalDistanceM, in.Seats)
	if amount <= 0 {
		return Booking{}, httpx.BadRequest("pick a longer stretch")
	}
	boardMin := interpolateMinutes(t.Stops, float64(in.BoardM))
	alightMin := interpolateMinutes(t.Stops, float64(in.AlightM))
	boardAt := t.route.pointAt(float64(in.BoardM))
	alightAt := t.route.pointAt(float64(in.AlightM))
	return Booking{
		TripID: t.ID, PassengerID: passengerID,
		BoardM: in.BoardM, AlightM: in.AlightM, BoardName: boardName, AlightName: alightName,
		BoardAt:  t.DepartureAt.Add(time.Duration(boardMin) * time.Minute),
		AlightAt: t.DepartureAt.Add(time.Duration(alightMin) * time.Minute),
		BoardLat: boardAt.Lat, BoardLng: boardAt.Lng, AlightLat: alightAt.Lat, AlightLng: alightAt.Lng,
		Seats: in.Seats, AmountKobo: amount, BoardingCode: boardingCode(), Status: Pending,
	}, nil
}

// checkSeatsAsked is the only limit on seats per booking: the trip's own seats,
// which come from the driver's registered vehicle. Whether that many are still
// free on the stretch is a separate check. The database only guarantees at
// least one seat (migration 0018).
func checkSeatsAsked(t *Trip, seats int) error {
	if seats < 1 {
		return httpx.BadRequest("you need to request at least 1 seat")
	}
	if seats > t.SeatsTotal {
		return httpx.BadRequest(fmt.Sprintf("this trip has %d seats in total, so you can't request %d", t.SeatsTotal, seats))
	}
	return nil
}

// driverOpen refuses new passengers while the driver is suspended or blocked.
// Seats people already hold are not affected. The passenger isn't told why.
func driverOpen(ctx context.Context, q db.DBTX, driverID string) error {
	err := restrict.CheckDriver(ctx, q, driverID)
	var he *httpx.Error
	if errors.As(err, &he) {
		return &httpx.Error{Status: http.StatusConflict, Code: "driver_unavailable", Message: "This driver isn't taking bookings right now. Look for another trip"}
	}
	return err
}

func (s *Service) Request(ctx context.Context, passengerID, tripID string, in RequestInput) (Booking, error) {
	if err := s.gate.CanBook(ctx, passengerID); err != nil {
		return Booking{}, err
	}
	if in.Seats == 0 {
		in.Seats = 1
	}
	if in.Seats < 1 { // the trip's own limit is checked once it is loaded
		return Booking{}, httpx.BadRequest("you need to request at least 1 seat")
	}
	t, err := s.store.getTrip(ctx, s.pool, tripID, false)
	if err != nil {
		return Booking{}, err
	}
	switch {
	case t.Status != Published:
		return Booking{}, httpx.Conflict("this trip isn't taking requests")
	case t.DriverID == passengerID:
		return Booking{}, httpx.BadRequest("you can't book your own trip")
	}
	if err := notTheirVehicle(ctx, s.pool, passengerID, t.DriverID); err != nil {
		return Booking{}, err
	}
	if err := driverOpen(ctx, s.pool, t.DriverID); err != nil {
		return Booking{}, err
	}
	if err := s.ensureRoute(ctx, &t); err != nil {
		slog.Warn("booking: could not plan legacy trip route", "trip", t.ID, "err", err)
	}
	b, err := s.newBookingRequest(&t, passengerID, in)
	if err != nil {
		return Booking{}, err
	}
	if !b.BoardAt.After(time.Now()) {
		return Booking{}, httpx.Conflict("the driver has already passed that pickup point")
	}
	if t.Approval == ApprovalAuto {
		b, err := s.requestApproved(ctx, passengerID, tripID, in)
		if err != nil {
			return Booking{}, err
		}
		s.notify.Send(t.DriverID, "booking.requested", map[string]string{"trip_id": t.ID, "booking_id": b.ID})
		s.notify.Send(passengerID, "booking.approved", map[string]any{"booking_id": b.ID, "pay_by": b.PayBy})
		return b, nil // auto-approved: the seat is theirs, so the boarding code stays visible
	}
	holds, err := s.store.heldSeats(ctx, s.pool, t.ID)
	if err != nil {
		return Booking{}, err
	}
	if seatsFree(t.SeatsTotal, holds, in.BoardM, in.AlightM) < in.Seats {
		return Booking{}, httpx.Conflict("trip full on that stretch")
	}
	b, err = s.store.insertBooking(ctx, s.pool, b)
	if err != nil {
		return Booking{}, err
	}
	s.notify.Send(t.DriverID, "booking.requested", map[string]string{"trip_id": t.ID, "booking_id": b.ID})
	b.BoardingCode = "" // shown once the seat is theirs
	return b, nil
}

// requestApproved books a seat on an auto-approval trip: the request is
// approved straight away, the seat is held and the passenger can pay at once.
// The trip row is locked so two requests can't both take the last seat.
func (s *Service) requestApproved(ctx context.Context, passengerID, tripID string, in RequestInput) (Booking, error) {
	var b Booking
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		t, err := s.store.getTrip(ctx, tx, tripID, true)
		if err != nil {
			return err
		}
		switch {
		case t.Status != Published:
			return httpx.Conflict("this trip isn't taking requests")
		case t.Approval != ApprovalAuto:
			return httpx.Conflict("this trip changed in the meantime; refresh and try again")
		}
		if err := driverOpen(ctx, tx, t.DriverID); err != nil {
			return err
		}
		nb, err := s.newBookingRequest(&t, passengerID, in)
		if err != nil {
			return err
		}
		if !nb.BoardAt.After(time.Now()) {
			return httpx.Conflict("the driver has already passed that pickup point")
		}
		holds, err := s.store.heldSeats(ctx, tx, t.ID)
		if err != nil {
			return err
		}
		if seatsFree(t.SeatsTotal, holds, in.BoardM, in.AlightM) < in.Seats {
			return httpx.Conflict("trip full on that stretch")
		}
		payBy := time.Now().Add(s.cfg.PayWindow)
		if nb.BoardAt.Before(payBy) {
			payBy = nb.BoardAt // can't pay after the car has left
		}
		nb.Status, nb.PayBy = Approved, &payBy
		b, err = s.store.insertBooking(ctx, tx, nb)
		return err
	})
	return b, err
}

// Approve holds the seat and starts the payment window. The trip row is
// locked so two approvals can't both take the last seat.
func (s *Service) Approve(ctx context.Context, driverID, bookingID string) (Booking, error) {
	var b Booking
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		cur, err := s.store.getBooking(ctx, tx, bookingID, false)
		if err != nil {
			return err
		}
		t, err := s.ownTrip(ctx, tx, driverID, cur.TripID, true)
		if err != nil {
			return httpx.NotFound("booking not found")
		}
		if t.Status != Published {
			return httpx.Conflict("this trip isn't taking requests")
		}
		if err := restrict.CheckDriver(ctx, tx, driverID); err != nil {
			return err
		}
		holds, err := s.store.heldSeats(ctx, tx, t.ID)
		if err != nil {
			return err
		}
		if seatsFree(t.SeatsTotal, holds, cur.BoardM, cur.AlightM) < cur.Seats {
			return httpx.Conflict("not enough seats left on that stretch")
		}
		payBy := time.Now().Add(s.cfg.PayWindow)
		if cur.BoardAt.Before(payBy) {
			payBy = cur.BoardAt // can't pay after the car has left
		}
		b, err = s.store.moveBooking(ctx, tx, bookingID, Pending, bookingChange{to: Approved, payBy: &payBy})
		return err
	})
	if err != nil {
		return b, err
	}
	s.notify.Send(b.PassengerID, "booking.approved", map[string]any{"booking_id": b.ID, "pay_by": b.PayBy})
	b.BoardingCode = "" // not for the driver
	return b, nil
}

func (s *Service) Decline(ctx context.Context, driverID, bookingID string) (Booking, error) {
	cur, err := s.store.getBooking(ctx, s.pool, bookingID, false)
	if err != nil {
		return cur, err
	}
	if _, err := s.ownTrip(ctx, s.pool, driverID, cur.TripID, false); err != nil {
		return cur, httpx.NotFound("booking not found")
	}
	b, err := s.store.moveBooking(ctx, s.pool, bookingID, Pending, bookingChange{to: Declined})
	if err == nil {
		s.notify.Send(b.PassengerID, "booking.declined", map[string]string{"booking_id": b.ID})
	}
	b.BoardingCode = "" // not for the driver
	return b, err
}

// Pay returns the account the passenger transfers into for this booking:
// a one-off account for the exact amount, open until pay_by. The seat is
// confirmed when the bank tells us the money arrived (ConfirmPaid).
func (s *Service) Pay(ctx context.Context, passengerID, bookingID string) (Booking, payment.CollectionAccount, error) {
	b, err := s.store.getBooking(ctx, s.pool, bookingID, false)
	if err != nil {
		return b, payment.CollectionAccount{}, err
	}
	if b.PassengerID != passengerID {
		return b, payment.CollectionAccount{}, httpx.NotFound("booking not found")
	}
	if b.Status != Approved || b.PayBy == nil {
		return b, payment.CollectionAccount{}, httpx.Conflict("this booking isn't waiting for payment")
	}
	if time.Now().After(*b.PayBy) {
		return b, payment.CollectionAccount{}, httpx.Conflict("seat released: payment not completed in time")
	}
	acct, err := s.money.Collection(ctx, b.ID, b.AmountKobo, *b.PayBy, "Booking "+b.ID[:8])
	return b, acct, err
}

// ConfirmPaid is called by money, inside its transaction, when a booking's
// payment lands. A booking that was released or cancelled meanwhile can't
// take it (money refunds it).
func (s *Service) ConfirmPaid(ctx context.Context, tx pgx.Tx, bookingID string) (bool, error) {
	cur, err := s.store.getBooking(ctx, tx, bookingID, true)
	if err != nil {
		return false, err
	}
	if cur.Status != Approved {
		return false, nil
	}
	_, err = s.store.moveBooking(ctx, tx, bookingID, Approved, bookingChange{to: Confirmed})
	return err == nil, err
}

// Paid tells both sides once the confirmation has committed.
func (s *Service) Paid(ctx context.Context, bookingID string) {
	b, err := s.store.getBooking(ctx, s.pool, bookingID, false)
	if err != nil {
		return
	}
	s.notify.Send(b.PassengerID, "booking.confirmed", map[string]string{"booking_id": b.ID, "trip_id": b.TripID})
	if t, err := s.store.getTrip(ctx, s.pool, b.TripID, false); err == nil {
		s.notify.Send(t.DriverID, "booking.confirmed", map[string]string{"trip_id": t.ID, "booking_id": b.ID})
	}
}

// CancelBooking: a passenger cancels their own booking, or a driver removes a
// passenger from their trip. A paid booking is refunded, in full unless the
// passenger cancels late (Rates.LateCancel). promised is the refund the app
// showed them, if any: they never get less than that without being asked again.
func (s *Service) CancelBooking(ctx context.Context, caller httpx.Identity, bookingID, reason string, promised *int64) (Booking, error) {
	var b Booking
	var t Trip
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		cur, err := s.store.getBooking(ctx, tx, bookingID, true)
		if err != nil {
			return err
		}
		t, err = s.store.getTrip(ctx, tx, cur.TripID, false)
		if err != nil {
			return err
		}
		isPassenger, isDriver := cur.PassengerID == caller.UserID, t.DriverID == caller.UserID
		if !isPassenger && !isDriver {
			return httpx.NotFound("booking not found")
		}
		if !canMove(cur.Status, Cancelled) {
			return httpx.Conflict("this booking can no longer be cancelled")
		}
		if t.Status != Published {
			return httpx.Conflict("the trip has already started")
		}
		if reason == "" {
			reason = map[bool]string{true: "cancelled by the passenger", false: "cancelled by the driver"}[isPassenger]
		}
		b, err = s.store.moveBooking(ctx, tx, bookingID, cur.Status, bookingChange{to: Cancelled, cancelledBy: &caller.UserID, reason: &reason})
		if err != nil {
			return err
		}
		if cur.Status != Confirmed {
			return nil
		}
		refund, fee := cur.AmountKobo, int64(0)
		if isPassenger {
			// The rules the booking was made under, which are also the ones the app showed.
			rates, err := s.ratesFor(ctx, tx, cur)
			if err != nil {
				return err
			}
			refund, fee = rates.CancelSplit(cur.AmountKobo, time.Until(cur.BoardAt))
		}
		if promised != nil && refund < *promised {
			return &httpx.Error{Status: http.StatusConflict, Code: "refund_changed", Message: "what you get back has changed; look again before you cancel"}
		}
		if fee == 0 {
			return s.money.Refund(ctx, tx, cur.ID, cur.PassengerID)
		}
		b.CancelFeeKobo = fee
		if err := s.store.setCancelFee(ctx, tx, cur.ID, fee); err != nil {
			return err
		}
		return s.money.RefundPart(ctx, tx, cur.ID, cur.PassengerID, "late-cancel", refund)
	})
	if err != nil {
		return b, err
	}
	other := t.DriverID
	if caller.UserID == t.DriverID {
		other = b.PassengerID
	}
	s.notify.Send(other, "booking.cancelled", map[string]string{"booking_id": b.ID, "trip_id": t.ID})
	b.BoardingCode = "" // no use once cancelled, and never for the driver
	return b, nil
}

// AdminCancelBooking takes one passenger off a trip, also when it is already on
// the road. They get everything they paid back and the driver isn't paid for
// them. shown is the refund the admin saw: if it has changed since, nothing
// happens.
func (s *Service) AdminCancelBooking(ctx context.Context, adminID, bookingID, reason string, shown *int64) (Booking, error) {
	seen, err := s.store.getBooking(ctx, s.pool, bookingID, false)
	if err != nil {
		return Booking{}, err
	}
	var b Booking
	var t Trip
	err = db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		// The trip first, as when a whole trip ends, so the two can't deadlock.
		var err error
		if t, err = s.store.getTrip(ctx, tx, seen.TripID, true); err != nil {
			return err
		}
		cur, err := s.store.getBooking(ctx, tx, bookingID, true)
		if err != nil {
			return err
		}
		if !canMove(cur.Status, Cancelled) || (t.Status != Published && t.Status != InProgress) {
			return httpx.Conflict("this booking can no longer be cancelled")
		}
		refund, err := s.cancelBookingTx(ctx, tx, cur, &adminID, reason)
		if err != nil {
			return err
		}
		if shown != nil && refund != *shown {
			return &httpx.Error{Status: http.StatusConflict, Code: "refund_changed", Message: "what they get back has changed. Look at the booking again before you cancel it"}
		}
		if err := activity.Log(ctx, tx, activity.Entry{AdminID: adminID, Action: activity.BookingCancelled, PersonID: cur.PassengerID,
			Others: []string{t.DriverID}, TripID: t.ID, BookingID: cur.ID, AmountKobo: refund, Reason: reason}); err != nil {
			return err
		}
		b, err = s.store.getBooking(ctx, tx, bookingID, false)
		return err
	})
	if err != nil {
		return Booking{}, err
	}
	s.track.drop(t.ID, b.PassengerID)
	for _, who := range []string{b.PassengerID, t.DriverID} {
		s.notify.Send(who, "booking.cancelled", map[string]string{"booking_id": b.ID, "trip_id": t.ID, "reason": reason})
	}
	b.BoardingCode = ""
	return b, nil
}

// maxBoardAttempts stops a driver guessing a passenger's 4-digit code.
const maxBoardAttempts = 5

// Board: at pickup the passenger shows their boarding code and the driver
// enters it. It's the proof the passenger was picked up: when the trip ends
// only boarded passengers pay the driver; the rest are refunded.
func (s *Service) Board(ctx context.Context, driverID, bookingID, code string) (Booking, error) {
	var b Booking
	var wrong error
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		cur, err := s.store.getBooking(ctx, tx, bookingID, true)
		if err != nil {
			return err
		}
		t, err := s.ownTrip(ctx, tx, driverID, cur.TripID, false)
		if err != nil {
			return httpx.NotFound("booking not found")
		}
		switch {
		case cur.Status != Confirmed:
			return httpx.Conflict("only a confirmed booking can board")
		case t.Status != InProgress:
			return httpx.Conflict("start the trip before picking passengers up")
		case cur.BoardedAt != nil:
			b = cur // already boarded: entering the code twice is harmless
			return nil
		}
		attempts, err := s.store.boardAttempts(ctx, tx, bookingID)
		if err != nil {
			return err
		}
		if attempts >= maxBoardAttempts {
			return httpx.TooMany("too many wrong codes for this passenger; contact support to sort it out")
		}
		if subtle.ConstantTimeCompare([]byte(strings.TrimSpace(code)), []byte(cur.BoardingCode)) != 1 {
			// Commit the count, then report the wrong code.
			wrong = httpx.BadRequest("that code doesn't match; ask the passenger to check it")
			return s.store.addBoardAttempt(ctx, tx, bookingID)
		}
		b, err = s.store.markBoarded(ctx, tx, bookingID)
		return err
	})
	if err != nil {
		return b, err
	}
	if wrong != nil {
		return b, wrong
	}
	b.BoardingCode = "" // the driver never sees codes, only whether they matched
	s.notify.Send(b.PassengerID, "booking.boarded", map[string]string{"booking_id": b.ID, "trip_id": b.TripID})
	return b, nil
}

// A driver may report a no-show only after really waiting at the stop:
// the planned pickup time plus noShowWait must have passed, and the app's
// last location (at most locationFresh old) must be within noShowRadiusM of
// the stop. Otherwise a driver could skip a passenger and still be paid.
const (
	noShowWait    = 10 * time.Minute
	noShowRadiusM = 300.0
	locationFresh = 2 * time.Minute
)

const didntShow = "didn't show up"

// NoShow: the driver is at the pickup stop and the passenger isn't. When
// the trip ends the passenger gets part of the fare back (NoShowRefundPct)
// and the rest is shared like a normal fare. Boarding the passenger later
// undoes it. A paid passenger who is neither boarded nor reported is
// refunded in full, as before.
func (s *Service) NoShow(ctx context.Context, driverID, bookingID string) (Booking, error) {
	var b Booking
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		cur, err := s.store.getBooking(ctx, tx, bookingID, true)
		if err != nil {
			return err
		}
		t, err := s.ownTrip(ctx, tx, driverID, cur.TripID, false)
		if err != nil {
			return httpx.NotFound("booking not found")
		}
		switch {
		case cur.Status != Confirmed:
			return httpx.Conflict("only a confirmed booking can be reported as a no-show")
		case t.Status != InProgress:
			return httpx.Conflict("start the trip first")
		case cur.BoardedAt != nil:
			return httpx.Conflict("this passenger is already on board")
		case cur.NoShowAt != nil:
			b = cur // already reported: doing it twice is harmless
			return nil
		case time.Now().Before(cur.BoardAt.Add(noShowWait)):
			return httpx.Conflict("wait at " + cur.BoardName + " until 10 minutes after the planned pickup time before reporting a no-show")
		}
		loc := s.track.last(t.ID)
		if loc == nil || time.Since(loc.At) > locationFresh {
			return httpx.Conflict("we can't see where you are; keep the app open with location on and try again")
		}
		if haversineM(loc.Lat, loc.Lng, cur.BoardLat, cur.BoardLng) > noShowRadiusM {
			return httpx.Conflict("you need to be at " + cur.BoardName + " to report a no-show")
		}
		b, err = s.store.markNoShow(ctx, tx, bookingID)
		return err
	})
	if err != nil {
		return b, err
	}
	b.BoardingCode = "" // not for the driver
	// Told straight away, so a passenger who is actually there can find the driver.
	s.notify.Send(b.PassengerID, "booking.no_show", map[string]string{"booking_id": b.ID, "trip_id": b.TripID})
	return b, nil
}

// AdminRefundNoShowFee settles a no-show dispute in the passenger's favour:
// the fee that was kept goes back to them. The driver keeps what they were
// paid, so the platform carries the driver's share of it.
func (s *Service) AdminRefundNoShowFee(ctx context.Context, adminID, bookingID string) (Booking, error) {
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		cur, err := s.store.getBooking(ctx, tx, bookingID, true)
		if err != nil {
			return err
		}
		if cur.Status != NoShow || cur.NoShowFeeKobo == 0 {
			return httpx.Conflict("there's no no-show fee to refund on this booking")
		}
		if err := s.money.RefundPart(ctx, tx, cur.ID, cur.PassengerID, "noshow-fee", cur.NoShowFeeKobo); err != nil {
			return err
		}
		note := "no-show fee refunded by support"
		if err := s.store.setNoShowFee(ctx, tx, cur.ID, 0, &note); err != nil {
			return err
		}
		return activity.Log(ctx, tx, activity.Entry{AdminID: adminID, Action: activity.NoShowRefunded, PersonID: cur.PassengerID,
			TripID: cur.TripID, BookingID: cur.ID, AmountKobo: cur.NoShowFeeKobo})
	})
	if err != nil {
		return Booking{}, err
	}
	b, err := s.store.getBooking(ctx, s.pool, bookingID, false)
	b.BoardingCode = ""
	return b, err
}

// Rate: after a completed trip, the passenger rates the driver and the driver rates the passenger.
func (s *Service) Rate(ctx context.Context, caller httpx.Identity, bookingID string, stars int, comment string) error {
	if stars < 1 || stars > 5 {
		return httpx.BadRequest("rating must be 1 to 5 stars")
	}
	b, err := s.store.getBooking(ctx, s.pool, bookingID, false)
	if err != nil {
		return err
	}
	t, err := s.store.getTrip(ctx, s.pool, b.TripID, false)
	if err != nil {
		return err
	}
	if b.Status != Completed {
		return httpx.Conflict("you can rate once the trip is complete")
	}
	var to string
	switch caller.UserID {
	case b.PassengerID:
		to = t.DriverID
	case t.DriverID:
		to = b.PassengerID
	default:
		return httpx.NotFound("booking not found")
	}
	return s.store.insertRating(ctx, b.ID, caller.UserID, to, stars, strings.TrimSpace(comment))
}

// ---------- views ----------

// PassengerBooking is a row on the passenger's "My trips" screen.
type PassengerBooking struct {
	Booking
	Board  Stop       `json:"board"`
	Alight Stop       `json:"alight"`
	Trip   TripStatus `json:"trip_status"`
	Driver DriverCard `json:"driver"`
	// What is coming back to the passenger, from the real transfer records:
	// the total of every refund queued for this booking and where it has got
	// to (ready, queued, sent or failed). Both are null when nothing
	// is being refunded.
	RefundKobo   *int64  `json:"refund_kobo"`
	RefundStatus *string `json:"refund_status"`
	// What the passenger gets back if they cancel now; null unless it's paid
	// and can still be cancelled.
	CancelRefundKobo *int64 `json:"cancel_refund_kobo"`
	// The late-cancellation rules, shortest notice first, so the app can say
	// them before anyone pays. Empty: cancelling always gives everything back.
	LateCancel []CancelRule `json:"late_cancel"`
	// The stars the caller gave on this booking, null until they rate.
	MyRating *int `json:"my_rating"`
	// The passenger's live "Share my trip" link; only on the booking's own page,
	// for its passenger, and omitted when nothing is shared.
	ShareURL *string `json:"share_url,omitempty"`
}

// CancelRule: cancel less than WithinMinutes before pickup, get RefundPct back.
type CancelRule struct {
	WithinMinutes int   `json:"within_minutes"`
	RefundPct     int64 `json:"refund_pct"`
}

func cancelRules(rates pricing.Rates) []CancelRule {
	out := []CancelRule{}
	for _, step := range rates.LateCancel {
		out = append(out, CancelRule{int(step.Within / time.Minute), step.RefundPct})
	}
	return out
}

func (s *Service) MyBookings(ctx context.Context, passengerID string) ([]PassengerBooking, error) {
	bs, err := s.store.passengerBookings(ctx, passengerID)
	if err != nil {
		return nil, err
	}
	return s.passengerViews(ctx, passengerID, bs)
}

func (s *Service) BookingDetail(ctx context.Context, caller httpx.Identity, id string) (PassengerBooking, error) {
	b, err := s.store.getBooking(ctx, s.pool, id, false)
	if err != nil {
		return PassengerBooking{}, err
	}
	t, err := s.store.getTrip(ctx, s.pool, b.TripID, false)
	if err != nil {
		return PassengerBooking{}, err
	}
	if b.PassengerID != caller.UserID && t.DriverID != caller.UserID && !s.isAdmin(ctx, caller.UserID) {
		return PassengerBooking{}, httpx.NotFound("booking not found")
	}
	views, err := s.passengerViews(ctx, caller.UserID, []Booking{b})
	if err != nil {
		return PassengerBooking{}, err
	}
	if caller.UserID == b.PassengerID && sharable(b, t) {
		if views[0].ShareURL, err = s.liveShare(ctx, b.ID); err != nil {
			return PassengerBooking{}, err
		}
	}
	if caller.UserID == t.DriverID {
		views[0].BoardingCode = ""                            // the passenger shows it at pickup; the driver can't look it up
		views[0].RefundKobo, views[0].RefundStatus = nil, nil // the passenger's money, not the driver's business
	}
	return views[0], nil
}

// passengerViews builds the booking screens. viewerID is who is looking: the
// rating shown is the one they gave.
func (s *Service) passengerViews(ctx context.Context, viewerID string, bs []Booking) ([]PassengerBooking, error) {
	ids := make([]string, len(bs))
	for i, b := range bs {
		ids[i] = b.ID
	}
	refunds, err := s.store.refundsFor(ctx, ids)
	if err != nil {
		return nil, err
	}
	given, err := s.store.ratingsGiven(ctx, viewerID, ids)
	if err != nil {
		return nil, err
	}
	tripIDs := make([]string, len(bs))
	for i, b := range bs {
		tripIDs[i] = b.TripID
	}
	trips, err := s.store.tripsByID(ctx, tripIDs)
	if err != nil {
		return nil, err
	}
	driverIDs := make([]string, 0, len(trips))
	for _, t := range trips {
		driverIDs = append(driverIDs, t.DriverID)
	}
	cards, err := s.store.driverCards(ctx, driverIDs)
	if err != nil {
		return nil, err
	}
	out := make([]PassengerBooking, 0, len(bs))
	for _, b := range bs {
		t, ok := trips[b.TripID]
		if !ok {
			return nil, httpx.NotFound("trip not found")
		}
		card, ok := cards[t.DriverID]
		if !ok {
			return nil, pgx.ErrNoRows // as driverCard did for a driver with no drivers row
		}
		rates, err := s.ratesFor(ctx, s.pool, b)
		if err != nil {
			return nil, err
		}
		if !b.Status.holdsSeat() && b.Status != Completed {
			b.BoardingCode = "" // only useful while the seat is yours
		}
		v := PassengerBooking{Booking: b, Board: bookingStop(t, b.BoardM, b.BoardName, b.BoardLat, b.BoardLng, b.BoardAt),
			Alight: bookingStop(t, b.AlightM, b.AlightName, b.AlightLat, b.AlightLng, b.AlightAt), Trip: t.Status, Driver: card, LateCancel: cancelRules(rates)}
		if viewerID == b.PassengerID && b.Status == Confirmed && t.Status == Published {
			refund, _ := rates.CancelSplit(b.AmountKobo, time.Until(b.BoardAt))
			v.CancelRefundKobo = &refund
		}
		if r, ok := refunds[b.ID]; ok {
			v.RefundKobo, v.RefundStatus = &r.kobo, &r.status
		}
		if stars, ok := given[b.ID]; ok {
			v.MyRating = &stars
		}
		out = append(out, v)
	}
	return out, nil
}

// bookingStop is the stop view of a boarding or alighting point remembered
// on a booking.
func bookingStop(t Trip, m int, name string, lat, lng float64, at time.Time) Stop {
	return Stop{
		Seq: anchorSeq(t.Stops, float64(m)), Name: name, Lat: lat, Lng: lng,
		MinutesAfterStart: int(at.Sub(t.DepartureAt).Round(time.Minute) / time.Minute),
		At:                at, DistanceFromStart: m,
	}
}

// Request is a row on the driver's booking-request screen.
type RequestView struct {
	Booking
	PassengerName   string   `json:"passenger_name"`
	PassengerRating *float64 `json:"passenger_rating"`
	// The passenger passed the identity check. It's optional for passengers,
	// so show it as a badge and let the driver decide.
	PassengerVerified bool `json:"passenger_verified"`
	Board             Stop `json:"board"`
	Alight            Stop `json:"alight"`
	// The stars the trip's driver gave this passenger, null until they rate.
	MyRating *int `json:"my_rating"`
}

func (s *Service) TripRequests(ctx context.Context, driverID, tripID string) ([]RequestView, error) {
	t, err := s.ownTrip(ctx, s.pool, driverID, tripID, false)
	if err != nil {
		return nil, err
	}
	return s.requestViews(ctx, t)
}

// AdminBooking is a booking as support sees it.
type AdminBooking struct {
	RequestView
	// What the passenger gets back if an admin cancels it now; null once it
	// can't be cancelled.
	AdminRefundKobo *int64 `json:"admin_refund_kobo"`
}

// AdminTripBookings is every booking on a trip, for support.
func (s *Service) AdminTripBookings(ctx context.Context, tripID string) ([]AdminBooking, error) {
	t, err := s.store.getTrip(ctx, s.pool, tripID, false)
	if err != nil {
		return nil, err
	}
	views, err := s.requestViews(ctx, t)
	if err != nil {
		return nil, err
	}
	out := make([]AdminBooking, len(views))
	for i, v := range views {
		out[i].RequestView = v
		if canMove(v.Status, Cancelled) && (t.Status == Published || t.Status == InProgress) {
			refund, err := s.store.cancelRefund(ctx, s.pool, v.ID)
			if err != nil {
				return nil, err
			}
			out[i].AdminRefundKobo = &refund
		}
	}
	return out, nil
}

func (s *Service) requestViews(ctx context.Context, t Trip) ([]RequestView, error) {
	bs, err := s.store.tripBookings(ctx, s.pool, t.ID)
	if err != nil {
		return nil, err
	}
	ids := make([]string, len(bs))
	for i, b := range bs {
		ids[i] = b.ID
	}
	given, err := s.store.ratingsGiven(ctx, t.DriverID, ids)
	if err != nil {
		return nil, err
	}
	passengerIDs := make([]string, len(bs))
	for i, b := range bs {
		passengerIDs[i] = b.PassengerID
	}
	cards, err := s.store.passengerCards(ctx, passengerIDs)
	if err != nil {
		return nil, err
	}
	out := make([]RequestView, 0, len(bs))
	for _, b := range bs {
		c := cards[b.PassengerID]
		name, rating, verified := c.name, c.rating, c.verified
		b.BoardingCode = "" // the passenger shows it at pickup; the driver can't look it up
		v := RequestView{Booking: b, PassengerName: name, PassengerRating: rating, PassengerVerified: verified,
			Board:  bookingStop(t, b.BoardM, b.BoardName, b.BoardLat, b.BoardLng, b.BoardAt),
			Alight: bookingStop(t, b.AlightM, b.AlightName, b.AlightLat, b.AlightLng, b.AlightAt)}
		if stars, ok := given[b.ID]; ok {
			v.MyRating = &stars
		}
		out = append(out, v)
	}
	return out, nil
}

// boardingCode is the 4-digit code the passenger shows the driver at pickup.
func boardingCode() string {
	n, _ := rand.Int(rand.Reader, big.NewInt(10_000))
	return fmt.Sprintf("%04d", n.Int64())
}

// notTheirVehicle refuses a seat in a car that is the passenger's own
// vehicle, even when someone else drives it: a driver can ride, but not in
// their own vehicle. Plates match however they are spaced.
func notTheirVehicle(ctx context.Context, q db.DBTX, passengerID, driverID string) error {
	var theirs bool
	err := q.QueryRow(ctx, `SELECT EXISTS (
		SELECT 1 FROM drivers mine JOIN drivers d ON d.user_id = $2
		WHERE mine.user_id = $1 AND mine.plate_number <> ''
			AND regexp_replace(upper(mine.plate_number), '[^A-Z0-9]', '', 'g') = regexp_replace(upper(d.plate_number), '[^A-Z0-9]', '', 'g'))`,
		passengerID, driverID).Scan(&theirs)
	if err != nil {
		return err
	}
	if theirs {
		return httpx.BadRequest("you can't book a seat in your own vehicle")
	}
	return nil
}
