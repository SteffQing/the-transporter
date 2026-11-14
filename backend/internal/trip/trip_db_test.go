package trip

import (
	"context"
	"errors"
	"net/http"
	"sync"
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/money"
	"github.com/steffqing/the-transporter/backend/internal/payment"
	"github.com/steffqing/the-transporter/backend/internal/places"
	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/secret"
	"github.com/steffqing/the-transporter/backend/internal/pricing"
)

const testKey = "ZGV2LW9ubHktaW5zZWN1cmUtZGF0YS1rZXktMzJieSE=" // 32 bytes, tests only

// events records what was pushed to whom.
type events struct {
	mu   sync.Mutex
	sent map[string][]string // userID -> event types
}

func (e *events) Send(userID, eventType string, _ any) {
	e.mu.Lock()
	defer e.mu.Unlock()
	if e.sent == nil {
		e.sent = map[string][]string{}
	}
	e.sent[userID] = append(e.sent[userID], eventType)
}

func (e *events) got(userID, eventType string) bool {
	e.mu.Lock()
	defer e.mu.Unlock()
	for _, ev := range e.sent[userID] {
		if ev == eventType {
			return true
		}
	}
	return false
}

// openGate lets everyone through: these tests are about what happens after.
type openGate struct{}

func (openGate) CanBook(context.Context, string) error             { return nil }
func (openGate) CanPublish(context.Context, string) error          { return nil }
func (openGate) VehicleSeats(context.Context, string) (int, error) { return 4, nil }

func setup(t *testing.T) (*Service, *pgxpool.Pool, *events) {
	t.Helper()
	pool := dbtest.New(t)
	box, err := secret.New(testKey)
	if err != nil {
		t.Fatal(err)
	}
	rates := pricing.Rates{CommissionPct: 15, MaxKoboPerKm: 15000, NoShowRefundPct: 50}
	m := money.NewService(pool, &payment.Mock{}, box, rates)
	ev := &events{}
	s := NewService(Config{PayWindow: 30 * time.Minute, Rates: rates}, pool, places.NewService(places.NewStore(pool)), m, ev, openGate{})
	m.SetBookings(s)
	return s, pool, ev
}

// paid puts a new passenger with a confirmed, fully paid booking on the trip.
func paid(t *testing.T, pool *pgxpool.Pool, tripID string) dbtest.Booking {
	t.Helper()
	b := dbtest.AddBooking(t, pool, tripID, "confirmed")
	dbtest.AddPayment(t, pool, b, "paid")
	return b
}

func bookingStatus(t *testing.T, pool *pgxpool.Pool, id string) string {
	t.Helper()
	return dbtest.One[string](t, pool, `SELECT status FROM bookings WHERE id = $1`, id)
}

func tripStatus(t *testing.T, pool *pgxpool.Pool, id string) string {
	t.Helper()
	return dbtest.One[string](t, pool, `SELECT status FROM trips WHERE id = $1`, id)
}

// transferTo is the total queued to a user as the given kind ("refund" or "payout").
func transferTo(t *testing.T, pool *pgxpool.Pool, userID, kind string) int64 {
	t.Helper()
	return dbtest.One[int64](t, pool, `SELECT COALESCE(SUM(amount_kobo), 0)::bigint FROM transfers WHERE user_id = $1 AND kind = $2`, userID, kind)
}

func httpStatus(err error) int {
	var he *httpx.Error
	if errors.As(err, &he) {
		return he.Status
	}
	return 0
}

func TestTripNobodyStartedIsCancelledAndRefunded(t *testing.T) {
	s, pool, ev := setup(t)
	ctx := context.Background()

	late, driver := dbtest.Trip(t, pool, "published", time.Now().Add(-2*time.Hour))
	payer := paid(t, pool, late)
	asker := dbtest.AddBooking(t, pool, late, "pending")
	// Still inside the hour the driver has to start: left alone.
	recent, _ := dbtest.Trip(t, pool, "published", time.Now().Add(-30*time.Minute))
	waiting := paid(t, pool, recent)

	s.sweepTrips(ctx)

	if got := tripStatus(t, pool, late); got != "cancelled" {
		t.Fatalf("overdue trip is %s, want cancelled", got)
	}
	if got := dbtest.One[string](t, pool, `SELECT cancel_reason FROM trips WHERE id = $1`, late); got != neverStarted {
		t.Fatalf("cancel reason = %q", got)
	}
	for _, b := range []dbtest.Booking{payer, asker} {
		if got := bookingStatus(t, pool, b.ID); got != "cancelled" {
			t.Fatalf("booking on the overdue trip is %s, want cancelled", got)
		}
	}
	if got := transferTo(t, pool, payer.PassengerID, "refund"); got != payer.AmountKobo {
		t.Fatalf("paid passenger refund = %d, want %d", got, payer.AmountKobo)
	}
	if got := transferTo(t, pool, asker.PassengerID, "refund"); got != 0 {
		t.Fatalf("passenger who never paid was refunded %d", got)
	}
	if got := transferTo(t, pool, driver, "payout"); got != 0 {
		t.Fatalf("driver who never started was paid %d", got)
	}
	if !ev.got(payer.PassengerID, "trip.cancelled") || !ev.got(driver, "trip.cancelled") {
		t.Fatal("passenger and driver should both be told the trip was cancelled")
	}
	if got := tripStatus(t, pool, recent); got != "published" {
		t.Fatalf("trip 30 minutes past departure is %s, want published", got)
	}
	if got := bookingStatus(t, pool, waiting.ID); got != "confirmed" {
		t.Fatalf("its booking is %s, want confirmed", got)
	}

	// Running again changes nothing (no second refund).
	s.sweepTrips(ctx)
	if got := transferTo(t, pool, payer.PassengerID, "refund"); got != payer.AmountKobo {
		t.Fatalf("after a second sweep the refund is %d, want %d", got, payer.AmountKobo)
	}
}

func TestTripNobodyCompletedPaysForBoardedAndRefundsTheRest(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()

	// Last stop was planned for 9 hours ago (departure 10h ago + 60 minutes).
	tripID, driver := dbtest.Trip(t, pool, "in_progress", time.Now().Add(-10*time.Hour))
	rode := paid(t, pool, tripID)
	missed := paid(t, pool, tripID)
	if _, err := pool.Exec(ctx, `UPDATE bookings SET boarded_at = now() WHERE id = $1`, rode.ID); err != nil {
		t.Fatal(err)
	}
	// Last stop planned 2 hours ago: the driver still has time to complete it.
	fresh, _ := dbtest.Trip(t, pool, "in_progress", time.Now().Add(-3*time.Hour))

	s.sweepTrips(ctx)

	if got := tripStatus(t, pool, tripID); got != "completed" {
		t.Fatalf("overdue trip is %s, want completed", got)
	}
	if got := bookingStatus(t, pool, rode.ID); got != "completed" {
		t.Fatalf("boarded passenger's booking is %s, want completed", got)
	}
	if got := bookingStatus(t, pool, missed.ID); got != "cancelled" {
		t.Fatalf("passenger who wasn't picked up has a %s booking, want cancelled", got)
	}
	if got := transferTo(t, pool, missed.PassengerID, "refund"); got != missed.AmountKobo {
		t.Fatalf("passenger who wasn't picked up refund = %d, want %d", got, missed.AmountKobo)
	}
	if got := transferTo(t, pool, rode.PassengerID, "refund"); got != 0 {
		t.Fatalf("boarded passenger was refunded %d", got)
	}
	if got, want := transferTo(t, pool, driver, "payout"), int64(85000); got != want { // N1,000 less 15%
		t.Fatalf("driver payout = %d, want %d (one boarded passenger)", got, want)
	}
	if got := tripStatus(t, pool, fresh); got != "in_progress" {
		t.Fatalf("trip within its completion window is %s, want in_progress", got)
	}
}

func TestDriverCompletesOnlyBoardedPassengersPay(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()
	tripID, driver := dbtest.Trip(t, pool, "in_progress", time.Now().Add(-time.Hour))
	rode, missed := paid(t, pool, tripID), paid(t, pool, tripID)

	if _, err := s.Board(ctx, driver, rode.ID, rode.Code); err != nil {
		t.Fatal(err)
	}
	if _, err := s.Complete(ctx, driver, tripID); err != nil {
		t.Fatal(err)
	}
	if got := transferTo(t, pool, driver, "payout"); got != 85000 {
		t.Fatalf("driver payout = %d, want 85000", got)
	}
	if got := transferTo(t, pool, missed.PassengerID, "refund"); got != missed.AmountKobo {
		t.Fatalf("refund for the passenger who wasn't picked up = %d, want %d", got, missed.AmountKobo)
	}
	if got := dbtest.One[string](t, pool, `SELECT cancel_reason FROM bookings WHERE id = $1`, missed.ID); got != notPickedUp {
		t.Fatalf("cancel reason = %q, want %q", got, notPickedUp)
	}
}

func TestBoardingCode(t *testing.T) {
	s, pool, ev := setup(t)
	ctx := context.Background()
	tripID, driver := dbtest.Trip(t, pool, "published", time.Now().Add(time.Hour))
	b := paid(t, pool, tripID)

	if _, err := s.Board(ctx, driver, b.ID, b.Code); httpStatus(err) != http.StatusConflict {
		t.Fatalf("boarding before the trip starts: %v, want a 409", err)
	}
	if _, err := s.Start(ctx, driver, tripID); err != nil {
		t.Fatal(err)
	}
	other := dbtest.User(t, pool, "Someone Else")
	if _, err := s.Board(ctx, other, b.ID, b.Code); httpStatus(err) != http.StatusNotFound {
		t.Fatalf("boarding by someone who isn't the driver: %v, want a 404", err)
	}
	if _, err := s.Board(ctx, driver, b.ID, "0000"); httpStatus(err) != http.StatusBadRequest {
		t.Fatalf("wrong code: %v, want a 400", err)
	}
	if got := dbtest.One[int](t, pool, `SELECT board_attempts FROM bookings WHERE id = $1`, b.ID); got != 1 {
		t.Fatalf("wrong codes counted = %d, want 1", got)
	}

	got, err := s.Board(ctx, driver, b.ID, " "+b.Code+" ")
	if err != nil {
		t.Fatal(err)
	}
	if got.BoardedAt == nil || got.BoardingCode != "" {
		t.Fatalf("boarded_at = %v, code shown to driver = %q; want a time and no code", got.BoardedAt, got.BoardingCode)
	}
	if !ev.got(b.PassengerID, "booking.boarded") {
		t.Fatal("passenger should be told they were boarded")
	}
	if _, err := s.Board(ctx, driver, b.ID, "9999"); err != nil {
		t.Fatalf("boarding someone already boarded should be harmless, got %v", err)
	}

	// The driver's views of the booking never include the code.
	reqs, err := s.TripRequests(ctx, driver, tripID)
	if err != nil {
		t.Fatal(err)
	}
	if len(reqs) != 1 || reqs[0].BoardingCode != "" || reqs[0].BoardedAt == nil {
		t.Fatalf("driver's request list: %+v", reqs)
	}
}

func TestBoardingCodeGuessesRunOut(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()
	tripID, driver := dbtest.Trip(t, pool, "in_progress", time.Now())
	b := paid(t, pool, tripID)

	for i := range maxBoardAttempts {
		if _, err := s.Board(ctx, driver, b.ID, "0000"); httpStatus(err) != http.StatusBadRequest {
			t.Fatalf("wrong guess %d: %v, want a 400", i+1, err)
		}
	}
	if _, err := s.Board(ctx, driver, b.ID, b.Code); httpStatus(err) != http.StatusTooManyRequests {
		t.Fatalf("after %d wrong guesses even the right code should be refused, got %v", maxBoardAttempts, err)
	}
}

func TestAdminCancelsTripOnTheRoad(t *testing.T) {
	s, pool, ev := setup(t)
	ctx := context.Background()
	tripID, driver := dbtest.Trip(t, pool, "in_progress", time.Now().Add(-time.Hour))
	b := paid(t, pool, tripID)
	admin := dbtest.User(t, pool, "Ada Admin")

	trip, err := s.AdminCancelTrip(ctx, admin, tripID, "car broke down")
	if err != nil {
		t.Fatal(err)
	}
	if trip.Status != TripOff || trip.CancelReason == nil || *trip.CancelReason != "car broke down" {
		t.Fatalf("trip after admin cancel: %+v", trip)
	}
	if got := transferTo(t, pool, b.PassengerID, "refund"); got != b.AmountKobo {
		t.Fatalf("refund = %d, want %d", got, b.AmountKobo)
	}
	if got := transferTo(t, pool, driver, "payout"); got != 0 {
		t.Fatalf("driver was paid %d for a cancelled trip", got)
	}
	if !ev.got(driver, "trip.cancelled") {
		t.Fatal("driver should be told")
	}
	if _, err := s.AdminCancelTrip(ctx, admin, tripID, ""); httpStatus(err) != http.StatusConflict {
		t.Fatalf("cancelling twice: %v, want a 409", err)
	}
	// A driver still can't cancel their own trip once it's on the road.
	other, otherDriver := dbtest.Trip(t, pool, "in_progress", time.Now())
	if _, err := s.CancelTrip(ctx, otherDriver, other, ""); httpStatus(err) != http.StatusConflict {
		t.Fatalf("driver cancelling a trip in progress: %v, want a 409", err)
	}
}

// Lokoja Main Market, the seeded trips' first stop.
const marketLat, marketLng = 7.8023, 6.7429

func TestNoShowSplitsTheFare(t *testing.T) {
	s, pool, ev := setup(t)
	ctx := context.Background()
	// Pickup was planned for 20 minutes ago and the driver is at the stop.
	tripID, driver := dbtest.Trip(t, pool, "in_progress", time.Now().Add(-20*time.Minute))
	rode, missing, skipped := paid(t, pool, tripID), paid(t, pool, tripID), paid(t, pool, tripID)
	s.DriverLocation(ctx, driver, marketLat, marketLng)

	if _, err := s.Board(ctx, driver, rode.ID, rode.Code); err != nil {
		t.Fatal(err)
	}
	got, err := s.NoShow(ctx, driver, missing.ID)
	if err != nil {
		t.Fatal(err)
	}
	if got.NoShowAt == nil || got.BoardingCode != "" {
		t.Fatalf("after reporting: no_show_at = %v, code shown = %q", got.NoShowAt, got.BoardingCode)
	}
	if !ev.got(missing.PassengerID, "booking.no_show") {
		t.Fatal("the passenger should be told straight away")
	}
	if _, err := s.NoShow(ctx, driver, missing.ID); err != nil {
		t.Fatalf("reporting twice should be harmless, got %v", err)
	}
	if _, err := s.NoShow(ctx, driver, rode.ID); httpStatus(err) != http.StatusConflict {
		t.Fatalf("reporting someone on board: %v, want a 409", err)
	}
	if _, err := s.Complete(ctx, driver, tripID); err != nil {
		t.Fatal(err)
	}

	if got := bookingStatus(t, pool, missing.ID); got != "no_show" {
		t.Fatalf("reported passenger's booking is %s, want no_show", got)
	}
	if got := dbtest.One[int64](t, pool, `SELECT no_show_fee_kobo FROM bookings WHERE id = $1`, missing.ID); got != 50000 {
		t.Fatalf("fee kept = %d, want 50000", got)
	}
	if got := transferTo(t, pool, missing.PassengerID, "refund"); got != 50000 {
		t.Fatalf("no-show refund = %d, want 50000 (half of N1,000)", got)
	}
	// Not boarded and not reported: still a full refund.
	if got := transferTo(t, pool, skipped.PassengerID, "refund"); got != skipped.AmountKobo {
		t.Fatalf("unreported passenger's refund = %d, want %d", got, skipped.AmountKobo)
	}
	// Driver: 85% of one full fare and of one N500 fee.
	if got, want := transferTo(t, pool, driver, "payout"), int64(85000+42500); got != want {
		t.Fatalf("driver payout = %d, want %d", got, want)
	}

	// Support sides with the passenger: the fee goes back too, once.
	b, err := s.AdminRefundNoShowFee(ctx, missing.ID)
	if err != nil {
		t.Fatal(err)
	}
	if b.NoShowFeeKobo != 0 {
		t.Fatalf("fee after support refund = %d, want 0", b.NoShowFeeKobo)
	}
	if got := transferTo(t, pool, missing.PassengerID, "refund"); got != missing.AmountKobo {
		t.Fatalf("total refunded after dispute = %d, want %d", got, missing.AmountKobo)
	}
	if _, err := s.AdminRefundNoShowFee(ctx, missing.ID); httpStatus(err) != http.StatusConflict {
		t.Fatalf("refunding the fee twice: %v, want a 409", err)
	}
	if _, err := s.AdminRefundNoShowFee(ctx, rode.ID); httpStatus(err) != http.StatusConflict {
		t.Fatalf("refunding a fee on a completed booking: %v, want a 409", err)
	}
}

func TestNoShowNeedsTheDriverToHaveWaitedAtTheStop(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()

	// Too early: pickup was planned 5 minutes ago.
	early, earlyDriver := dbtest.Trip(t, pool, "in_progress", time.Now().Add(-5*time.Minute))
	b1 := paid(t, pool, early)
	s.DriverLocation(ctx, earlyDriver, marketLat, marketLng)
	if _, err := s.NoShow(ctx, earlyDriver, b1.ID); httpStatus(err) != http.StatusConflict {
		t.Fatalf("reporting 5 minutes after pickup time: %v, want a 409", err)
	}

	tripID, driver := dbtest.Trip(t, pool, "in_progress", time.Now().Add(-20*time.Minute))
	b2 := paid(t, pool, tripID)
	// No location from the app at all.
	if _, err := s.NoShow(ctx, driver, b2.ID); httpStatus(err) != http.StatusConflict {
		t.Fatalf("reporting with no location: %v, want a 409", err)
	}
	// About 2 km from the stop.
	s.DriverLocation(ctx, driver, marketLat+0.02, marketLng)
	if _, err := s.NoShow(ctx, driver, b2.ID); httpStatus(err) != http.StatusConflict {
		t.Fatalf("reporting from 2 km away: %v, want a 409", err)
	}
	if got := dbtest.One[bool](t, pool, `SELECT no_show_at IS NULL FROM bookings WHERE id = $1`, b2.ID); !got {
		t.Fatal("a refused report must not mark the booking")
	}
	// At the stop: accepted.
	s.DriverLocation(ctx, driver, marketLat+0.001, marketLng)
	if _, err := s.NoShow(ctx, driver, b2.ID); err != nil {
		t.Fatalf("reporting from the stop: %v", err)
	}
}

func TestBoardingAfterANoShowReportPaysInFull(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()
	tripID, driver := dbtest.Trip(t, pool, "in_progress", time.Now().Add(-20*time.Minute))
	b := paid(t, pool, tripID)
	s.DriverLocation(ctx, driver, marketLat, marketLng)

	if _, err := s.NoShow(ctx, driver, b.ID); err != nil {
		t.Fatal(err)
	}
	// The passenger runs up; the driver enters the code.
	got, err := s.Board(ctx, driver, b.ID, b.Code)
	if err != nil {
		t.Fatal(err)
	}
	if got.NoShowAt != nil || got.BoardedAt == nil {
		t.Fatalf("after boarding: no_show_at = %v, boarded_at = %v", got.NoShowAt, got.BoardedAt)
	}
	if _, err := s.Complete(ctx, driver, tripID); err != nil {
		t.Fatal(err)
	}
	if got := bookingStatus(t, pool, b.ID); got != "completed" {
		t.Fatalf("booking is %s, want completed", got)
	}
	if got := transferTo(t, pool, b.PassengerID, "refund"); got != 0 {
		t.Fatalf("boarded passenger was refunded %d", got)
	}
	if got := transferTo(t, pool, driver, "payout"); got != 85000 {
		t.Fatalf("driver payout = %d, want 85000", got)
	}
}

func TestDriverSeesWhichPassengersAreVerified(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()
	tripID, driver := dbtest.Trip(t, pool, "published", time.Now().Add(24*time.Hour))
	checked := dbtest.AddBooking(t, pool, tripID, "pending")
	unchecked := dbtest.AddBooking(t, pool, tripID, "pending")
	if _, err := pool.Exec(ctx, `UPDATE users SET id_verified_at = now() WHERE id = $1`, checked.PassengerID); err != nil {
		t.Fatal(err)
	}
	reqs, err := s.TripRequests(ctx, driver, tripID)
	if err != nil {
		t.Fatal(err)
	}
	seen := map[string]bool{}
	for _, r := range reqs {
		seen[r.ID] = r.PassengerVerified
	}
	if len(reqs) != 2 || !seen[checked.ID] || seen[unchecked.ID] {
		t.Fatalf("verified flags = %v, want only %s true", seen, checked.ID)
	}
}
