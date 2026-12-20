package trip

import (
	"context"
	"math"
	"sort"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/money"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/pricing"
)

// Notifier pushes realtime events to a user's apps (the realtime hub).
type Notifier interface {
	Send(userID, eventType string, data any)
}

// Gatekeeper answers "is this person allowed to do this yet?" (verification + consent).
type Gatekeeper interface {
	CanBook(ctx context.Context, userID string) error    // nil, or an httpx error saying what's missing
	CanPublish(ctx context.Context, userID string) error // same, for drivers
	VehicleSeats(ctx context.Context, driverID string) (int, error)
}

type Config struct {
	PayWindow time.Duration
	Rates     pricing.Rates
}

type Service struct {
	cfg    Config
	pool   *pgxpool.Pool
	store  *store
	money  *money.Service
	notify Notifier
	gate   Gatekeeper
	track  *tracker
}

func NewService(cfg Config, pool *pgxpool.Pool, m *money.Service, n Notifier, g Gatekeeper) *Service {
	s := &Service{cfg: cfg, pool: pool, store: &store{pool}, money: m, notify: n, gate: g}
	s.track = newTracker(s)
	return s
}

var lagos = mustLoad("Africa/Lagos")

func mustLoad(name string) *time.Location {
	loc, err := time.LoadLocation(name)
	if err != nil {
		return time.FixedZone("WAT", 3600) // Nigeria has no daylight saving
	}
	return loc
}

// ---------- publishing ----------

// PublishStop is one stop the driver enters on the way: where it is, what to
// call it, and how long after departure the car gets there.
type PublishStop struct {
	Name              string  `json:"name"`
	Area              string  `json:"area"`
	City              string  `json:"city"`
	Lat               float64 `json:"lat"`
	Lng               float64 `json:"lng"`
	MinutesAfterStart int     `json:"minutes_after_start"`
}

type PublishInput struct {
	DepartureAt      time.Time     `json:"departure_at"`
	Seats            int           `json:"seats"`
	ContributionKobo int64         `json:"contribution_kobo"` // per seat, whole route
	Notes            string        `json:"notes"`
	Approval         string        `json:"approval"` // "manual" (default) or "auto"
	Stops            []PublishStop `json:"stops"`
}

// Publish creates a trip the driver is already planning to make.
func (s *Service) Publish(ctx context.Context, driverID string, in PublishInput) (Trip, error) {
	if err := s.gate.CanPublish(ctx, driverID); err != nil {
		return Trip{}, err
	}
	approval := strings.ToLower(strings.TrimSpace(in.Approval))
	if approval == "" {
		approval = ApprovalManual
	}
	now := time.Now()
	switch {
	case in.DepartureAt.Before(now.Add(30 * time.Minute)):
		return Trip{}, httpx.BadRequest("departure must be at least 30 minutes from now")
	case in.DepartureAt.After(now.Add(30 * 24 * time.Hour)):
		return Trip{}, httpx.BadRequest("you can publish trips up to 30 days ahead")
	case len(in.Stops) < 2 || len(in.Stops) > 8:
		return Trip{}, httpx.BadRequest("a trip needs a start, an end, and at most 6 stops in between")
	case len(in.Notes) > 300:
		return Trip{}, httpx.BadRequest("notes can be at most 300 characters")
	case approval != ApprovalManual && approval != ApprovalAuto:
		return Trip{}, httpx.BadRequest("approval must be manual or auto")
	}
	maxSeats, err := s.gate.VehicleSeats(ctx, driverID)
	if err != nil {
		return Trip{}, err
	}
	if in.Seats < 1 || in.Seats > maxSeats {
		return Trip{}, httpx.BadRequest("seats must be between 1 and your vehicle's passenger seats")
	}

	t := Trip{DriverID: driverID, Approval: approval, DepartureAt: in.DepartureAt, SeatsTotal: in.Seats, ContributionKobo: in.ContributionKobo, Notes: in.Notes}
	type coord struct{ lat, lng float64 }
	seen := map[coord]bool{}
	for i, st := range in.Stops {
		name, area, city := strings.TrimSpace(st.Name), strings.TrimSpace(st.Area), strings.TrimSpace(st.City)
		if name == "" || city == "" {
			return Trip{}, httpx.BadRequest("each stop needs a name and a city")
		}
		if st.Lat < -90 || st.Lat > 90 || st.Lng < -180 || st.Lng > 180 {
			return Trip{}, httpx.BadRequest("each stop needs a valid lat and lng")
		}
		c := coord{st.Lat, st.Lng}
		if seen[c] {
			return Trip{}, httpx.BadRequest("each stop can appear only once")
		}
		seen[c] = true
		if i == 0 && st.MinutesAfterStart != 0 {
			return Trip{}, httpx.BadRequest("the first stop is the departure, so its time offset must be 0")
		}
		if i > 0 && st.MinutesAfterStart <= in.Stops[i-1].MinutesAfterStart {
			return Trip{}, httpx.BadRequest("each stop must come later than the one before it")
		}
		dist := 0
		if i > 0 {
			prev := t.Stops[i-1]
			dist = prev.DistanceFromStart + int(haversineM(prev.Lat, prev.Lng, st.Lat, st.Lng)*1.3)
		}
		t.Stops = append(t.Stops, Stop{
			Seq: i, Name: name, Area: area, City: city, Lat: st.Lat, Lng: st.Lng,
			MinutesAfterStart: st.MinutesAfterStart, DistanceFromStart: dist,
		})
	}
	t.TotalDistanceM = t.Stops[len(t.Stops)-1].DistanceFromStart
	if t.TotalDistanceM <= 0 {
		return Trip{}, httpx.BadRequest("the stops are too close together")
	}
	if max := s.cfg.Rates.MaxContribution(t.TotalDistanceM); in.ContributionKobo <= 0 || in.ContributionKobo > max {
		return Trip{}, httpx.BadRequest("contribution per seat must be above zero and at most the cost-sharing limit for this distance")
	}

	err = db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		var err error
		t.ID, err = s.store.insertTrip(ctx, tx, t)
		return err
	})
	if err != nil {
		return Trip{}, err
	}
	return s.store.getTrip(ctx, s.pool, t.ID, false)
}

func outOfRange(lat, lng float64) bool {
	return lat < -90 || lat > 90 || lng < -180 || lng > 180
}

// haversineM is the great-circle distance in metres.
func haversineM(lat1, lng1, lat2, lng2 float64) float64 {
	const earthR = 6_371_000.0
	rad := math.Pi / 180
	dLat := (lat2 - lat1) * rad
	dLng := (lng2 - lng1) * rad
	h := math.Sin(dLat/2)*math.Sin(dLat/2) +
		math.Cos(lat1*rad)*math.Cos(lat2*rad)*math.Sin(dLng/2)*math.Sin(dLng/2)
	return 2 * earthR * math.Asin(math.Sqrt(h))
}

// ---------- searching ----------

// stopMatchRadiusM is how close a picked place must be to a trip stop to
// count as boarding/alighting there. Towns and landmarks from place search are
// often near a stop without sharing its city name (Zariagi is 11 km from the
// Lokoja stop).
const stopMatchRadiusM = 25000

type SearchQuery struct {
	FromCity       string `json:"from_city"`
	ToCity         string `json:"to_city"`
	Date           string `json:"date"` // YYYY-MM-DD, Lagos time
	Seats          int    `json:"seats"`
	SearchRadiusKm int    `json:"search_radius_km"` // pickup search horizon; destination matching stays fixed
	// Optional coordinates of the places the passenger picked. When set, stops
	// within stopMatchRadiusM also match (in addition to the city names).
	FromLat, FromLng *float64 `json:"-"`
	ToLat, ToLng     *float64 `json:"-"`
}

// Result is one trip card in search results.
type Result struct {
	TripID    string     `json:"trip_id"`
	Approval  string     `json:"approval"` // "manual" or "auto"
	Board     Stop       `json:"board"`
	Alight    Stop       `json:"alight"`
	Driver    DriverCard `json:"driver"`
	SeatsLeft int        `json:"seats_left"` // on this segment
	PriceKobo int64      `json:"price_kobo"` // per seat, for this segment
}

func (s *Service) Search(ctx context.Context, q SearchQuery) ([]Result, error) {
	q.FromCity, q.ToCity = strings.TrimSpace(q.FromCity), strings.TrimSpace(q.ToCity)
	if (q.FromLat == nil) != (q.FromLng == nil) {
		return nil, httpx.BadRequest("from_lat and from_lng must be given together")
	}
	if (q.ToLat == nil) != (q.ToLng == nil) {
		return nil, httpx.BadRequest("to_lat and to_lng must be given together")
	}
	if (q.FromCity == "" && q.FromLat == nil) || (q.ToCity == "" && q.ToLat == nil) {
		return nil, httpx.BadRequest("choose where you're leaving from and where you're going")
	}
	if q.FromLat != nil && outOfRange(*q.FromLat, *q.FromLng) || q.ToLat != nil && outOfRange(*q.ToLat, *q.ToLng) {
		return nil, httpx.BadRequest("coordinates are out of range")
	}
	day, err := time.ParseInLocation("2006-01-02", q.Date, lagos)
	if err != nil {
		return nil, httpx.BadRequest("date must look like 2026-11-20")
	}
	if q.Seats < 1 {
		q.Seats = 1
	}
	if q.SearchRadiusKm == 0 {
		q.SearchRadiusKm = 25
	}
	if q.SearchRadiusKm < 5 || q.SearchRadiusKm > 100 {
		return nil, httpx.BadRequest("search_radius_km must be between 5 and 100")
	}
	matches, err := s.store.search(ctx, q, day, day.Add(24*time.Hour))
	if err != nil {
		return nil, err
	}
	out := make([]Result, 0, len(matches))
	cards := map[string]DriverCard{}
	for _, m := range matches {
		t, err := s.store.getTrip(ctx, s.pool, m.tripID, false)
		if err != nil {
			return nil, err
		}
		holds, err := s.store.heldSeats(ctx, s.pool, t.ID)
		if err != nil {
			return nil, err
		}
		card, ok := cards[t.DriverID]
		if !ok {
			if card, err = s.store.driverCard(ctx, t.DriverID); err != nil {
				return nil, err
			}
			cards[t.DriverID] = card
		}
		board, alight := t.Stops[m.boardSeq], t.Stops[m.alightSeq]
		out = append(out, Result{
			TripID: t.ID, Approval: t.Approval, Board: board, Alight: alight, Driver: card,
			SeatsLeft: seatsFree(t.SeatsTotal, holds, m.boardSeq, m.alightSeq),
			PriceKobo: pricing.SegmentFare(t.ContributionKobo, alight.DistanceFromStart-board.DistanceFromStart, t.TotalDistanceM, 1),
		})
	}
	sort.Slice(out, func(i, j int) bool { return out[i].Board.At.Before(out[j].Board.At) })
	return out, nil
}

// ---------- viewing ----------

// Detail is the trip details screen: route, driver, and (when the passenger
// has picked stops) seats and price for their segment.
type Detail struct {
	Trip
	Driver   DriverCard   `json:"driver"`
	Segment  *SegmentInfo `json:"segment,omitempty"`
	Location *Location    `json:"location,omitempty"` // live, only while in progress and only for people on the trip
}

type SegmentInfo struct {
	BoardSeq  int   `json:"board_seq"`
	AlightSeq int   `json:"alight_seq"`
	SeatsLeft int   `json:"seats_left"`
	PriceKobo int64 `json:"price_kobo"` // per seat
}

func (s *Service) Detail(ctx context.Context, caller httpx.Identity, tripID string, board, alight *int) (Detail, error) {
	t, err := s.store.getTrip(ctx, s.pool, tripID, false)
	if err != nil {
		return Detail{}, err
	}
	d := Detail{Trip: t}
	if d.Driver, err = s.store.driverCard(ctx, t.DriverID); err != nil {
		return d, err
	}
	if board != nil && alight != nil {
		if *board < 0 || *alight >= len(t.Stops) || *board >= *alight {
			return d, httpx.BadRequest("pick a pickup stop before your drop-off stop")
		}
		holds, err := s.store.heldSeats(ctx, s.pool, t.ID)
		if err != nil {
			return d, err
		}
		seg := t.Stops[*alight].DistanceFromStart - t.Stops[*board].DistanceFromStart
		d.Segment = &SegmentInfo{
			BoardSeq: *board, AlightSeq: *alight,
			SeatsLeft: seatsFree(t.SeatsTotal, holds, *board, *alight),
			PriceKobo: pricing.SegmentFare(t.ContributionKobo, seg, t.TotalDistanceM, 1),
		}
	}
	if t.Status == InProgress && s.onTrip(ctx, caller, t) {
		d.Location = s.track.last(t.ID)
	}
	return d, nil
}

func (s *Service) onTrip(ctx context.Context, caller httpx.Identity, t Trip) bool {
	if caller.UserID == t.DriverID || caller.Role == "admin" {
		return true
	}
	bs, err := s.store.tripBookings(ctx, s.pool, t.ID, Confirmed)
	if err != nil {
		return false
	}
	for _, b := range bs {
		if b.PassengerID == caller.UserID {
			return true
		}
	}
	return false
}

// DriverTrip is a row on the driver's "My trips" screen.
type DriverTrip struct {
	Trip
	Pending        int `json:"pending_requests"`
	SeatsConfirmed int `json:"seats_confirmed"`
}

func (s *Service) DriverTrips(ctx context.Context, driverID string) ([]DriverTrip, error) {
	trips, err := s.store.driverTrips(ctx, driverID)
	if err != nil {
		return nil, err
	}
	out := make([]DriverTrip, len(trips))
	for i, t := range trips {
		out[i].Trip = t
		bs, err := s.store.tripBookings(ctx, s.pool, t.ID, Pending, Confirmed)
		if err != nil {
			return nil, err
		}
		for _, b := range bs {
			if b.Status == Pending {
				out[i].Pending++
			} else {
				out[i].SeatsConfirmed += b.Seats
			}
		}
	}
	return out, nil
}

func (s *Service) AdminTrips(ctx context.Context, status string) ([]AdminTrip, error) {
	return s.store.recentTrips(ctx, status)
}

// ---------- running the trip ----------

func (s *Service) ownTrip(ctx context.Context, q db.DBTX, driverID, tripID string, lock bool) (Trip, error) {
	t, err := s.store.getTrip(ctx, q, tripID, lock)
	if err != nil {
		return t, err
	}
	if t.DriverID != driverID {
		return t, httpx.NotFound("trip not found")
	}
	return t, nil
}

// Start: the driver has set off. Unanswered requests expire and unpaid
// approvals lose their seat; confirmed passengers get live tracking.
func (s *Service) Start(ctx context.Context, driverID, tripID string) (Trip, error) {
	var riders []string
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		t, err := s.ownTrip(ctx, tx, driverID, tripID, true)
		if err != nil {
			return err
		}
		if t.Status != Published {
			return httpx.Conflict("only a published trip can be started")
		}
		if time.Until(t.DepartureAt) > 2*time.Hour {
			return httpx.Conflict("you can start a trip up to 2 hours before departure")
		}
		if err := s.store.setTripStatus(ctx, tx, tripID, []TripStatus{Published}, InProgress, nil); err != nil {
			return err
		}
		bs, err := s.store.tripBookings(ctx, tx, tripID, Pending, Approved, Confirmed)
		if err != nil {
			return err
		}
		for _, b := range bs {
			switch b.Status {
			case Pending:
				_, err = s.store.moveBooking(ctx, tx, b.ID, Pending, bookingChange{to: Expired})
			case Approved:
				_, err = s.store.moveBooking(ctx, tx, b.ID, Approved, bookingChange{to: Released})
			case Confirmed:
				riders = append(riders, b.PassengerID)
			}
			if err != nil {
				return err
			}
		}
		return nil
	})
	if err != nil {
		return Trip{}, err
	}
	s.track.begin(driverID, tripID, riders)
	for _, r := range riders {
		s.notify.Send(r, "trip.started", map[string]string{"trip_id": tripID})
	}
	return s.store.getTrip(ctx, s.pool, tripID, false)
}

// Complete: everyone's been dropped off. Boarded passengers' bookings
// complete and the driver's payout is queued (one transfer for the whole
// trip); confirmed passengers who were never picked up are refunded. All in
// one transaction.
func (s *Service) Complete(ctx context.Context, driverID, tripID string) (Trip, error) {
	var done tripEnd
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		t, err := s.ownTrip(ctx, tx, driverID, tripID, true)
		if err != nil {
			return err
		}
		done, err = s.completeTx(ctx, tx, t)
		return err
	})
	if err != nil {
		return Trip{}, err
	}
	s.afterComplete(done)
	return s.store.getTrip(ctx, s.pool, tripID, false)
}

// tripEnd is who to tell once a trip's ending has committed.
type tripEnd struct {
	tripID, driverID string
	wasInProgress    bool
	completed        []string // passengers whose booking completed (or was settled as a no-show)
	cancelled        []string // passengers whose booking was cancelled
	reason           string
}

const notPickedUp = "not picked up"

// completeTx ends a trip in progress. Call with the trip row locked.
func (s *Service) completeTx(ctx context.Context, tx pgx.Tx, t Trip) (tripEnd, error) {
	out := tripEnd{tripID: t.ID, driverID: t.DriverID, wasInProgress: true, reason: notPickedUp}
	if err := s.store.setTripStatus(ctx, tx, t.ID, []TripStatus{InProgress}, TripDone, nil); err != nil {
		return out, err
	}
	bs, err := s.store.tripBookings(ctx, tx, t.ID, Confirmed)
	if err != nil {
		return out, err
	}
	var amounts []int64
	for _, b := range bs {
		if b.BoardedAt == nil && b.NoShowAt != nil {
			// The driver waited at the stop and the passenger wasn't there:
			// part of the fare goes back, the rest is shared like a fare.
			refund, fee := s.cfg.Rates.NoShowSplit(b.AmountKobo)
			reason := didntShow
			if _, err := s.store.moveBooking(ctx, tx, b.ID, Confirmed, bookingChange{to: NoShow, reason: &reason}); err != nil {
				return out, err
			}
			if err := s.store.setNoShowFee(ctx, tx, b.ID, fee, nil); err != nil {
				return out, err
			}
			if err := s.money.RefundPart(ctx, tx, b.ID, b.PassengerID, "noshow", refund); err != nil {
				return out, err
			}
			if fee > 0 {
				amounts = append(amounts, fee)
			}
			out.completed = append(out.completed, b.PassengerID)
			continue
		}
		if b.BoardedAt == nil {
			// Paid, never picked up and never reported missing: the passenger gets their money back.
			reason := notPickedUp
			if _, err := s.store.moveBooking(ctx, tx, b.ID, Confirmed, bookingChange{to: Cancelled, reason: &reason}); err != nil {
				return out, err
			}
			if err := s.money.Refund(ctx, tx, b.ID, b.PassengerID); err != nil {
				return out, err
			}
			out.cancelled = append(out.cancelled, b.PassengerID)
			continue
		}
		if _, err := s.store.moveBooking(ctx, tx, b.ID, Confirmed, bookingChange{to: Completed}); err != nil {
			return out, err
		}
		amounts = append(amounts, b.AmountKobo)
		out.completed = append(out.completed, b.PassengerID)
	}
	return out, s.money.Payout(ctx, tx, t.ID, t.DriverID, amounts)
}

func (s *Service) afterComplete(e tripEnd) {
	s.track.end(e.driverID, e.tripID)
	for _, p := range e.completed {
		s.notify.Send(p, "trip.completed", map[string]string{"trip_id": e.tripID})
	}
	for _, p := range e.cancelled {
		s.notify.Send(p, "trip.cancelled", map[string]string{"trip_id": e.tripID, "reason": e.reason})
	}
}

// CancelTrip: the driver isn't going. Every paid passenger is refunded in full, to their bank account.
func (s *Service) CancelTrip(ctx context.Context, driverID, tripID, reason string) (Trip, error) {
	if reason == "" {
		reason = "the driver cancelled the trip"
	}
	var off tripEnd
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		t, err := s.ownTrip(ctx, tx, driverID, tripID, true)
		if err != nil {
			return err
		}
		off, err = s.cancelTx(ctx, tx, t, []TripStatus{Published}, &driverID, reason)
		return err
	})
	if err != nil {
		return Trip{}, err
	}
	s.afterCancel(off, false)
	return s.store.getTrip(ctx, s.pool, tripID, false)
}

// AdminCancelTrip lets support call a trip off, even one already on the
// road (a breakdown, a dispute). Every paid passenger is refunded in full
// and the driver is not paid.
func (s *Service) AdminCancelTrip(ctx context.Context, adminID, tripID, reason string) (Trip, error) {
	if reason == "" {
		reason = "cancelled by support"
	}
	var off tripEnd
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		t, err := s.store.getTrip(ctx, tx, tripID, true)
		if err != nil {
			return err
		}
		off, err = s.cancelTx(ctx, tx, t, []TripStatus{Published, InProgress}, &adminID, reason)
		return err
	})
	if err != nil {
		return Trip{}, err
	}
	s.afterCancel(off, true)
	return s.store.getTrip(ctx, s.pool, tripID, false)
}

// cancelTx calls a trip off and refunds every paid booking. Call with the
// trip row locked. by is who cancelled (nil when the system did).
func (s *Service) cancelTx(ctx context.Context, tx pgx.Tx, t Trip, from []TripStatus, by *string, reason string) (tripEnd, error) {
	out := tripEnd{tripID: t.ID, driverID: t.DriverID, wasInProgress: t.Status == InProgress, reason: reason}
	if err := s.store.setTripStatus(ctx, tx, t.ID, from, TripOff, &reason); err != nil {
		return out, err
	}
	bs, err := s.store.tripBookings(ctx, tx, t.ID, Pending, Approved, Confirmed)
	if err != nil {
		return out, err
	}
	for _, b := range bs {
		if _, err := s.store.moveBooking(ctx, tx, b.ID, b.Status, bookingChange{to: Cancelled, cancelledBy: by, reason: &reason}); err != nil {
			return out, err
		}
		if b.Status == Confirmed {
			if err := s.money.Refund(ctx, tx, b.ID, b.PassengerID); err != nil {
				return out, err
			}
		}
		out.cancelled = append(out.cancelled, b.PassengerID)
	}
	return out, nil
}

// afterCancel tells the passengers, and the driver too when it wasn't the
// driver who cancelled.
func (s *Service) afterCancel(e tripEnd, tellDriver bool) {
	if e.wasInProgress {
		s.track.end(e.driverID, e.tripID)
	}
	data := map[string]string{"trip_id": e.tripID, "reason": e.reason}
	for _, p := range e.cancelled {
		s.notify.Send(p, "trip.cancelled", data)
	}
	if tellDriver {
		s.notify.Send(e.driverID, "trip.cancelled", data)
	}
}
