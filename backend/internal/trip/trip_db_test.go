package trip

import (
	"context"
	"errors"
	"math"
	"net/http"
	"sync"
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/money"
	"github.com/steffqing/the-transporter/backend/internal/payment"
	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/secret"
	"github.com/steffqing/the-transporter/backend/internal/pricing"
	"github.com/steffqing/the-transporter/backend/internal/routing"
	"github.com/steffqing/the-transporter/backend/migrations"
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
	return setupWith(t, nil)
}

func setupWith(t *testing.T, router Router) (*Service, *pgxpool.Pool, *events) {
	t.Helper()
	pool := dbtest.New(t)
	box, err := secret.New(testKey)
	if err != nil {
		t.Fatal(err)
	}
	rates := pricing.Rates{CommissionPct: 15, MaxKoboPerKm: 15000, NoShowRefundPct: 50}
	m := money.NewService(pool, &payment.Mock{}, box, rates)
	ev := &events{}
	s := NewService(Config{PayWindow: 30 * time.Minute, Rates: rates}, pool, m, ev, openGate{}, router)
	m.SetBookings(s)
	return s, pool, ev
}

// bendRouter plans a route from A to B that bends slightly (0.005° of
// latitude) at its midpoint, so points on the route can be told apart from
// points merely near the straight line between the ends.
type bendRouter struct{}

func (bendRouter) Route(_ context.Context, fromLat, fromLng, toLat, toLng float64) (routing.Route, error) {
	midLat, midLng := (fromLat+toLat)/2+0.005, (fromLng+toLng)/2
	return routing.Route{
		DistanceM: int(math.Round(haversineM(fromLat, fromLng, midLat, midLng) + haversineM(midLat, midLng, toLat, toLng))),
		DurationS: 240 * 60,
		Geometry:  []routing.Point{{Lat: fromLat, Lng: fromLng}, {Lat: midLat, Lng: midLng}, {Lat: toLat, Lng: toLng}},
	}, nil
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
	support := dbtest.User(t, pool, "Sam Support")
	b, err := s.AdminRefundNoShowFee(ctx, support, missing.ID)
	if err != nil {
		t.Fatal(err)
	}
	if b.NoShowFeeKobo != 0 {
		t.Fatalf("fee after support refund = %d, want 0", b.NoShowFeeKobo)
	}
	if got := transferTo(t, pool, missing.PassengerID, "refund"); got != missing.AmountKobo {
		t.Fatalf("total refunded after dispute = %d, want %d", got, missing.AmountKobo)
	}
	if _, err := s.AdminRefundNoShowFee(ctx, support, missing.ID); httpStatus(err) != http.StatusConflict {
		t.Fatalf("refunding the fee twice: %v, want a 409", err)
	}
	if _, err := s.AdminRefundNoShowFee(ctx, support, rode.ID); httpStatus(err) != http.StatusConflict {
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

func TestPublishPlansTheRouteAndBooksAlongIt(t *testing.T) {
	s, pool, _ := setupWith(t, bendRouter{})
	ctx := context.Background()
	driver := dbtest.User(t, pool, "Dele Driver")
	dbtest.Driver(t, pool, driver)

	from := Place{Name: "Kabba", City: "Kabba", Lat: 7.8287, Lng: 6.0731}
	to := Place{Name: "Minna", City: "Minna", Lat: 9.6139, Lng: 6.5569}
	midLat, midLng := (from.Lat+to.Lat)/2+0.005, (from.Lng+to.Lng)/2
	dep := time.Now().Add(3 * time.Hour).Truncate(time.Second)
	trip, err := s.Publish(ctx, driver, PublishInput{
		From: from, To: to, DepartureAt: dep, Seats: 4, ContributionKobo: 800000, Approval: ApprovalAuto,
	})
	if err != nil {
		t.Fatal(err)
	}
	wantTotal := int(math.Round(haversineM(from.Lat, from.Lng, midLat, midLng) + haversineM(midLat, midLng, to.Lat, to.Lng)))
	if trip.TotalDistanceM != wantTotal {
		t.Fatalf("total distance = %d, want the road distance %d", trip.TotalDistanceM, wantTotal)
	}
	if len(trip.Stops) != 2 || trip.Stops[0].Name != "Kabba" || trip.Stops[1].Name != "Minna" ||
		trip.Stops[0].DistanceFromStart != 0 || trip.Stops[1].DistanceFromStart != wantTotal {
		t.Fatalf("stops = %+v", trip.Stops)
	}
	if got := trip.Stops[1].MinutesAfterStart; got < 239 || got > 241 {
		t.Fatalf("arrival minutes = %d, want about 240", got)
	}
	if !dbtest.One[bool](t, pool, `SELECT route IS NOT NULL AND ST_GeometryType(route) = 'ST_LineString' FROM trips WHERE id = $1`, trip.ID) {
		t.Fatal("the route should be stored with the trip")
	}

	// A pickup halfway down the first stretch of the route and a drop-off
	// halfway down the second: neither is a stop.
	lat1, lng1 := (from.Lat+midLat)/2, (from.Lng+midLng)/2
	lat2, lng2 := (midLat+to.Lat)/2, (midLng+to.Lng)/2
	wantBoard := int(math.Round(haversineM(from.Lat, from.Lng, lat1, lng1)))
	date := dep.In(lagos).Format("2006-01-02")
	find := func(q SearchQuery) []Result {
		t.Helper()
		res, err := s.Search(ctx, q)
		if err != nil {
			t.Fatalf("search: %v", err)
		}
		return res
	}
	res := find(SearchQuery{FromCity: "Zariagi", ToCity: "Lapai", Date: date, SearchRadiusKm: 25,
		FromLat: &lat1, FromLng: &lng1, ToLat: &lat2, ToLng: &lng2})
	if len(res) != 1 || res[0].TripID != trip.ID {
		t.Fatalf("results = %+v, want the trip", res)
	}
	r := res[0]
	if r.Board.Name != "Zariagi" || r.Alight.Name != "Lapai" {
		t.Fatalf("points named %q → %q, want the picked places", r.Board.Name, r.Alight.Name)
	}
	if d := r.Board.DistanceFromStart - wantBoard; d < -150 || d > 150 {
		t.Fatalf("board at %d m, want about %d m", r.Board.DistanceFromStart, wantBoard)
	}
	if r.Alight.DistanceFromStart <= wantBoard || r.Alight.DistanceFromStart >= trip.TotalDistanceM {
		t.Fatalf("alight at %d m, want between %d and %d", r.Alight.DistanceFromStart, wantBoard, trip.TotalDistanceM)
	}
	if r.SeatsLeft != 4 {
		t.Fatalf("seats left = %d, want 4", r.SeatsLeft)
	}
	wantFare := pricing.SegmentFare(800000, r.Alight.DistanceFromStart-r.Board.DistanceFromStart, trip.TotalDistanceM, 1)
	if r.PriceKobo != wantFare {
		t.Fatalf("fare = %d, want %d for the stretch along the route", r.PriceKobo, wantFare)
	}

	// Off the route on the destination side: no match. (8.0, 5.5) is about
	// 65 km west of the route.
	farLat, farLng := 8.0, 5.5
	if got := find(SearchQuery{FromCity: "Zariagi", ToCity: "Abaji", Date: date, SearchRadiusKm: 25,
		FromLat: &lat1, FromLng: &lng1, ToLat: &farLat, ToLng: &farLng}); len(got) != 0 {
		t.Fatalf("destination far off the route matched: %+v", got)
	}
	// Reversed direction: no match.
	if got := find(SearchQuery{FromCity: "Lapai", ToCity: "Zariagi", Date: date, SearchRadiusKm: 25,
		FromLat: &lat2, FromLng: &lng2, ToLat: &lat1, ToLng: &lng1}); len(got) != 0 {
		t.Fatalf("reversed search matched: %+v", got)
	}
	// A pickup about 30 km off the route (8.0, 6.4 is west of the first
	// stretch) only matches with a wider pickup radius.
	offLat, offLng := 8.0, 6.4
	if got := find(SearchQuery{FromCity: "Off", ToCity: "Lapai", Date: date, SearchRadiusKm: 25,
		FromLat: &offLat, FromLng: &offLng, ToLat: &lat2, ToLng: &lng2}); len(got) != 0 {
		t.Fatalf("pickup 30 km off with a 25 km radius matched: %+v", got)
	}
	if got := find(SearchQuery{FromCity: "Off", ToCity: "Lapai", Date: date, SearchRadiusKm: 50,
		FromLat: &offLat, FromLng: &offLng, ToLat: &lat2, ToLng: &lng2}); len(got) != 1 {
		t.Fatalf("pickup 30 km off with a 50 km radius: %+v", got)
	}
	// City names alone still match the stops.
	if got := find(SearchQuery{FromCity: "Kabba", ToCity: "Minna", Date: date, SearchRadiusKm: 25}); len(got) != 1 ||
		got[0].Board.DistanceFromStart != 0 || got[0].Alight.DistanceFromStart != trip.TotalDistanceM {
		t.Fatalf("city search = %+v, want the whole route", got)
	}

	// Booking the stretch along the route.
	passenger := dbtest.User(t, pool, "Pat Passenger")
	b, err := s.Request(ctx, passenger, trip.ID, RequestInput{
		BoardM: r.Board.DistanceFromStart, AlightM: r.Alight.DistanceFromStart, BoardName: "Zariagi", AlightName: "Lapai", Seats: 2,
	})
	if err != nil {
		t.Fatal(err)
	}
	if b.Status != Approved || b.BoardingCode == "" {
		t.Fatalf("auto-approval booking = %s, code %q", b.Status, b.BoardingCode)
	}
	if want := r.PriceKobo * 2; b.AmountKobo != want {
		t.Fatalf("amount = %d, want %d for 2 seats", b.AmountKobo, want)
	}
	if b.BoardAt.Sub(dep) < 0 || !b.BoardAt.Before(b.AlightAt) || math.Abs(b.BoardLat-lat1) > 0.002 || math.Abs(b.BoardLng-lng1) > 0.002 {
		t.Fatalf("booking snapshot: board at %v (%v, %v), alight at %v", b.BoardAt, b.BoardLat, b.BoardLng, b.AlightAt)
	}
	// Only 2 seats are left on that stretch.
	other := dbtest.User(t, pool, "Another Passenger")
	if _, err := s.Request(ctx, other, trip.ID, RequestInput{
		BoardM: r.Board.DistanceFromStart, AlightM: r.Alight.DistanceFromStart, Seats: 3,
	}); httpStatus(err) != http.StatusConflict {
		t.Fatalf("requesting 3 seats over the held stretch: %v, want a 409", err)
	}
	// The stretch after the first passenger gets off is empty again.
	if _, err := s.Request(ctx, other, trip.ID, RequestInput{
		BoardM: r.Alight.DistanceFromStart, AlightM: trip.TotalDistanceM, Seats: 4,
	}); err != nil {
		t.Fatalf("booking the stretch after the drop-off: %v", err)
	}
	views, err := s.MyBookings(ctx, passenger)
	if err != nil || len(views) != 1 {
		t.Fatalf("my bookings = %v, %v", views, err)
	}
	if v := views[0]; v.Board.Name != "Zariagi" || v.Alight.Name != "Lapai" ||
		v.Board.DistanceFromStart != r.Board.DistanceFromStart || v.Board.City != "" {
		t.Fatalf("booking view = %+v / %+v", v.Board, v.Alight)
	}
}

func TestSearchPlansTheRouteForTripsPublishedBeforeRoutes(t *testing.T) {
	s, pool, _ := setupWith(t, bendRouter{})
	ctx := context.Background()
	dep := time.Now().Add(3 * time.Hour).Truncate(time.Second)
	tripID, _ := dbtest.Trip(t, pool, "published", dep)
	if dbtest.One[bool](t, pool, `SELECT route IS NOT NULL FROM trips WHERE id = $1`, tripID) {
		t.Fatal("the seeded trip should start without a route")
	}
	// dbtest.Trip's stops are Lokoja Main Market (7.8023, 6.7429) → Ganaja
	// Junction (7.7820, 6.7230); bendRouter bends 0.005° north in between.
	midLat, midLng := (7.8023+7.7820)/2+0.005, (6.7429+6.7230)/2
	lat1, lng1 := (7.8023+midLat)/2, (6.7429+midLng)/2
	lat2, lng2 := 7.7820, 6.7230
	date := dep.In(lagos).Format("2006-01-02")
	res, err := s.Search(ctx, SearchQuery{FromCity: "Zariagi", ToCity: "Ganaja", Date: date, SearchRadiusKm: 25,
		FromLat: &lat1, FromLng: &lng1, ToLat: &lat2, ToLng: &lng2})
	if err != nil {
		t.Fatal(err)
	}
	if len(res) != 1 || res[0].TripID != tripID {
		t.Fatalf("results = %+v, want the old trip matched along its planned route", res)
	}
	wantBoard := int(math.Round(haversineM(7.8023, 6.7429, lat1, lng1)))
	if d := res[0].Board.DistanceFromStart - wantBoard; d < -150 || d > 150 {
		t.Fatalf("board at %d m, want about %d m", res[0].Board.DistanceFromStart, wantBoard)
	}
	if d := res[0].Alight.DistanceFromStart - res[0].Board.DistanceFromStart; d <= 0 {
		t.Fatalf("alight %d m is not after board %d m", res[0].Alight.DistanceFromStart, res[0].Board.DistanceFromStart)
	}
	if !dbtest.One[bool](t, pool, `SELECT route IS NOT NULL FROM trips WHERE id = $1`, tripID) {
		t.Fatal("the planned route should be saved on the trip")
	}
}

func TestABookingCanTakeAsManySeatsAsTheTripHas(t *testing.T) {
	s, pool, _ := setupWith(t, bendRouter{})
	ctx := context.Background()
	tripID, _ := dbtest.Trip(t, pool, "published", time.Now().Add(3*time.Hour))
	if _, err := pool.Exec(ctx, `UPDATE trips SET seats_total = 14 WHERE id = $1`, tripID); err != nil {
		t.Fatal(err)
	}
	request := func(seats int) (Booking, error) {
		return s.Request(ctx, dbtest.User(t, pool, "Group Lead"), tripID, RequestInput{BoardM: 0, AlightM: 1000, Seats: seats})
	}
	one, err := request(1)
	if err != nil {
		t.Fatal(err)
	}
	// More than the old cap of 8, up to the trip's own seats.
	b, err := request(14)
	if err != nil {
		t.Fatalf("booking all 14 seats: %v", err)
	}
	if b.Seats != 14 || b.AmountKobo != 14*one.AmountKobo {
		t.Fatalf("booking = %d seats for %d kobo, want 14 seats for %d", b.Seats, b.AmountKobo, 14*one.AmountKobo)
	}
	if _, err := request(0); err != nil {
		t.Fatalf("asking for no number of seats should mean 1: %v", err)
	}
	for _, seats := range []int{-1, 15, 400} {
		_, err := request(seats)
		if httpStatus(err) != http.StatusBadRequest {
			t.Fatalf("booking %d seats: %v, want a 400", seats, err)
		}
	}
	// The database keeps only the floor.
	if _, err := pool.Exec(ctx, `UPDATE bookings SET seats = 0 WHERE id = $1`, b.ID); err == nil {
		t.Fatal("the database accepted a booking with no seats")
	}
	if _, err := pool.Exec(ctx, `UPDATE bookings SET seats = 40 WHERE id = $1`, b.ID); err != nil {
		t.Fatalf("the database should not cap seats: %v", err)
	}
}

func TestSeatsAreCheckedAgainstTheTripOnAutoApprovedTripsToo(t *testing.T) {
	s, pool, _ := setupWith(t, bendRouter{})
	ctx := context.Background()
	tripID, _ := dbtest.Trip(t, pool, "published", time.Now().Add(3*time.Hour))
	if _, err := pool.Exec(ctx, `UPDATE trips SET seats_total = 7, approval = 'auto' WHERE id = $1`, tripID); err != nil {
		t.Fatal(err)
	}
	request := func(seats int) error {
		_, err := s.Request(ctx, dbtest.User(t, pool, "Group Lead"), tripID, RequestInput{BoardM: 0, AlightM: 1000, Seats: seats})
		return err
	}
	if err := request(8); httpStatus(err) != http.StatusBadRequest {
		t.Fatalf("8 seats on a 7-seat trip: %v, want a 400", err)
	}
	if err := request(5); err != nil {
		t.Fatal(err)
	}
	// Within the trip's size but not free any more: the existing 409.
	if err := request(3); httpStatus(err) != http.StatusConflict {
		t.Fatalf("3 seats with 2 free: %v, want a 409", err)
	}
}

func TestBookingSeatsMigrationRollsBackWithoutTouchingBigBookings(t *testing.T) {
	_, pool, _ := setup(t)
	ctx := context.Background()
	down, err := migrations.FS.ReadFile("0018_open_booking_seats.down.sql")
	if err != nil {
		t.Fatal(err)
	}
	up, err := migrations.FS.ReadFile("0018_open_booking_seats.up.sql")
	if err != nil {
		t.Fatal(err)
	}
	run := func(sql []byte) {
		t.Helper()
		if _, err := pool.Exec(ctx, string(sql)); err != nil {
			t.Fatal(err)
		}
	}
	tripID, _ := dbtest.Trip(t, pool, "published", time.Now().Add(3*time.Hour))
	b := dbtest.AddBooking(t, pool, tripID, "confirmed")

	// No booking over 8: the old limit comes back, and the migration reapplies.
	run(down)
	if _, err := pool.Exec(ctx, `UPDATE bookings SET seats = 9 WHERE id = $1`, b.ID); err == nil {
		t.Fatal("9 seats accepted after rolling back to a limit of 8")
	}
	run(up)

	// With one: rolling back works, keeps it, and it can still be refunded.
	if _, err := pool.Exec(ctx, `UPDATE bookings SET seats = 12 WHERE id = $1`, b.ID); err != nil {
		t.Fatal(err)
	}
	run(down)
	if got := dbtest.One[int](t, pool, `SELECT seats FROM bookings WHERE id = $1`, b.ID); got != 12 {
		t.Fatalf("seats after rollback = %d, want 12", got)
	}
	if _, err := pool.Exec(ctx, `UPDATE bookings SET status = 'cancelled' WHERE id = $1`, b.ID); err != nil {
		t.Fatalf("cancelling the large booking after rollback: %v", err)
	}
}

func TestGroupBookingsMigrationRollsBackWithoutTouchingBigBookings(t *testing.T) {
	_, pool, _ := setup(t)
	ctx := context.Background()
	down, err := migrations.FS.ReadFile("0017_group_bookings.down.sql")
	if err != nil {
		t.Fatal(err)
	}
	up, err := migrations.FS.ReadFile("0017_group_bookings.up.sql")
	if err != nil {
		t.Fatal(err)
	}
	run := func(sql []byte) {
		t.Helper()
		if _, err := pool.Exec(ctx, string(sql)); err != nil {
			t.Fatal(err)
		}
	}
	tripID, _ := dbtest.Trip(t, pool, "published", time.Now().Add(3*time.Hour))
	b := dbtest.AddBooking(t, pool, tripID, "confirmed")

	// No large booking: the old limit comes back, and the migration reapplies.
	run(down)
	if _, err := pool.Exec(ctx, `UPDATE bookings SET seats = 6 WHERE id = $1`, b.ID); err == nil {
		t.Fatal("6 seats accepted after rolling back to a limit of 4")
	}
	run(up)

	// With one: rolling back works, keeps it, and it can still be refunded.
	if _, err := pool.Exec(ctx, `UPDATE bookings SET seats = 6 WHERE id = $1`, b.ID); err != nil {
		t.Fatal(err)
	}
	run(down)
	if got := dbtest.One[int](t, pool, `SELECT seats FROM bookings WHERE id = $1`, b.ID); got != 6 {
		t.Fatalf("seats after rollback = %d, want 6", got)
	}
	if _, err := pool.Exec(ctx, `UPDATE bookings SET status = 'cancelled' WHERE id = $1`, b.ID); err != nil {
		t.Fatalf("cancelling the large booking after rollback: %v", err)
	}
}

func TestThePayReminderGoesOutOnce(t *testing.T) {
	s, pool, ev := setup(t)
	ctx := context.Background()
	tripID, _ := dbtest.Trip(t, pool, "published", time.Now().Add(24*time.Hour))
	soon, early, short := dbtest.AddBooking(t, pool, tripID, "approved"), dbtest.AddBooking(t, pool, tripID, "approved"), dbtest.AddBooking(t, pool, tripID, "approved")
	for id, window := range map[string][2]string{soon.ID: {"21 minutes", "9 minutes"}, early.ID: {"5 minutes", "25 minutes"}, short.ID: {"1 minute", "9 minutes"}} {
		if _, err := pool.Exec(ctx, `UPDATE bookings SET decided_at = now() - $2::text::interval, pay_by = now() + $3::text::interval WHERE id = $1`, id, window[0], window[1]); err != nil {
			t.Fatal(err)
		}
	}
	s.remindToPay(ctx)
	s.remindToPay(ctx) // as after a restart
	if got := ev.sent[soon.PassengerID]; len(got) != 1 || got[0] != "booking.pay_soon" {
		t.Fatalf("events = %v, want one reminder", got)
	}
	if len(ev.sent[early.PassengerID])+len(ev.sent[short.PassengerID]) != 0 {
		t.Fatal("reminded someone too early, or right after their approval")
	}
}

func TestCancellingLateKeepsAFeeForTheDriver(t *testing.T) {
	s, pool, _ := setup(t)
	s.cfg.Rates.LateCancel = []pricing.CancelStep{{Within: 2 * time.Hour, RefundPct: 50}, {Within: 24 * time.Hour, RefundPct: 75}}
	ctx := context.Background()
	soon, driver := dbtest.Trip(t, pool, "published", time.Now().Add(time.Hour))
	late, moved, rode := paid(t, pool, soon), paid(t, pool, soon), paid(t, pool, soon)
	if _, err := pool.Exec(ctx, `UPDATE bookings SET board_at = now() + interval '1 hour' WHERE trip_id = $1`, soon); err != nil {
		t.Fatal(err)
	}
	as := func(id string) httpx.Identity { return httpx.Identity{UserID: id, Role: "rider"} }

	v, err := s.BookingDetail(ctx, as(late.PassengerID), late.ID)
	if err != nil || v.CancelRefundKobo == nil || *v.CancelRefundKobo != late.AmountKobo/2 || len(v.LateCancel) != 2 {
		t.Fatalf("before cancelling: %v %v, %v; want half back", v.CancelRefundKobo, v.LateCancel, err)
	}
	// The app showed a better refund a moment ago: nothing happens until they've seen the new one.
	shown := late.AmountKobo * 75 / 100
	if _, err := s.CancelBooking(ctx, as(late.PassengerID), late.ID, "", &shown); httpStatus(err) != http.StatusConflict {
		t.Fatalf("cancelling for less than was shown: %v, want a 409", err)
	}
	if got := bookingStatus(t, pool, late.ID); got != "confirmed" {
		t.Fatalf("booking is %s after a refused cancellation", got)
	}
	b, err := s.CancelBooking(ctx, as(late.PassengerID), late.ID, "", v.CancelRefundKobo)
	if err != nil || b.CancelFeeKobo != late.AmountKobo/2 {
		t.Fatalf("cancel: fee %d, %v", b.CancelFeeKobo, err)
	}
	if got := transferTo(t, pool, late.PassengerID, "refund"); got != late.AmountKobo/2 {
		t.Fatalf("refund = %d, want half", got)
	}
	// The driver taking someone off costs that passenger nothing.
	if _, err := s.CancelBooking(ctx, httpx.Identity{UserID: driver, Role: "driver"}, moved.ID, "", nil); err != nil {
		t.Fatal(err)
	}
	if got := transferTo(t, pool, moved.PassengerID, "refund"); got != moved.AmountKobo {
		t.Fatalf("refund when the driver cancels = %d, want all of it", got)
	}

	if _, err := s.Start(ctx, driver, soon); err != nil {
		t.Fatal(err)
	}
	if _, err := s.Board(ctx, driver, rode.ID, rode.Code); err != nil {
		t.Fatal(err)
	}
	if _, err := s.Complete(ctx, driver, soon); err != nil {
		t.Fatal(err)
	}
	if got, want := transferTo(t, pool, driver, "payout"), int64(85000+42500); got != want {
		t.Fatalf("payout = %d, want %d: a full fare and the fee, minus commission", got, want)
	}
}

func TestALateFeeGoesBackWhenTheTripIsCalledOff(t *testing.T) {
	s, pool, _ := setup(t)
	s.cfg.Rates.LateCancel = []pricing.CancelStep{{Within: 48 * time.Hour, RefundPct: 0}}
	ctx := context.Background()
	tripID, driver := dbtest.Trip(t, pool, "published", time.Now().Add(24*time.Hour))
	b := paid(t, pool, tripID)
	if _, err := s.CancelBooking(ctx, httpx.Identity{UserID: b.PassengerID, Role: "rider"}, b.ID, "", nil); err != nil {
		t.Fatal(err)
	}
	if got := transferTo(t, pool, b.PassengerID, "refund"); got != 0 {
		t.Fatalf("refund = %d, want none", got)
	}
	if _, err := s.CancelTrip(ctx, driver, tripID, ""); err != nil {
		t.Fatal(err)
	}
	if got := transferTo(t, pool, b.PassengerID, "refund"); got != b.AmountKobo {
		t.Fatalf("refund after the trip was called off = %d, want all of it", got)
	}
}

func TestBookingsShowTheRefundFromTheRealTransfer(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()
	tripID, _ := dbtest.Trip(t, pool, "published", time.Now().Add(24*time.Hour))
	b := paid(t, pool, tripID)
	plain := dbtest.AddBooking(t, pool, tripID, "pending")

	who := httpx.Identity{UserID: b.PassengerID, Role: "rider"}
	view := func() PassengerBooking {
		t.Helper()
		v, err := s.BookingDetail(ctx, who, b.ID)
		if err != nil {
			t.Fatal(err)
		}
		return v
	}
	if v := view(); v.RefundKobo != nil || v.RefundStatus != nil {
		t.Fatalf("refund before any cancellation = %v %v, want none", v.RefundKobo, v.RefundStatus)
	}

	// Cancelling a paid booking owes the refund, which waits to be withdrawn.
	if _, err := s.CancelBooking(ctx, who, b.ID, "", nil); err != nil {
		t.Fatal(err)
	}
	if v := view(); v.RefundStatus == nil || *v.RefundStatus != "ready" {
		t.Fatalf("a new refund is %v, want ready", v.RefundStatus)
	}
	for _, tc := range []struct{ transfer, want string }{
		{"ready", "ready"},
		{"requested", "requested"},
		{"needs_account", "needs_account"},
		{"queued", "queued"},
		{"pending", "queued"}, // accepted by the bank, not finished
		{"sent", "sent"},
		{"failed", "failed"},
	} {
		if _, err := pool.Exec(ctx, `UPDATE transfers SET status = $2 WHERE booking_id = $1`, b.ID, tc.transfer); err != nil {
			t.Fatal(err)
		}
		v := view()
		if v.RefundKobo == nil || *v.RefundKobo != b.AmountKobo || v.RefundStatus == nil || *v.RefundStatus != tc.want {
			t.Fatalf("transfer %s: refund = %v %v, want %d %s", tc.transfer, v.RefundKobo, v.RefundStatus, b.AmountKobo, tc.want)
		}
	}

	// A second refund on the same booking adds up, and the least finished one sets the status.
	if _, err := pool.Exec(ctx, `UPDATE transfers SET status = 'sent' WHERE booking_id = $1`, b.ID); err != nil {
		t.Fatal(err)
	}
	if _, err := pool.Exec(ctx, `INSERT INTO transfers (kind, user_id, booking_id, amount_kobo, reference, status)
		VALUES ('refund', $1, $2, 5000, 'refund:test:second', 'queued')`, b.PassengerID, b.ID); err != nil {
		t.Fatal(err)
	}
	if v := view(); *v.RefundKobo != b.AmountKobo+5000 || *v.RefundStatus != "queued" {
		t.Fatalf("two refunds = %d %s, want %d queued", *v.RefundKobo, *v.RefundStatus, b.AmountKobo+5000)
	}

	// It's on the list too, and a booking nobody refunded has none.
	list, err := s.MyBookings(ctx, b.PassengerID)
	if err != nil || len(list) != 1 || list[0].RefundKobo == nil {
		t.Fatalf("list = %+v, err %v: want the refund on the booking", list, err)
	}
	list, err = s.MyBookings(ctx, plain.PassengerID)
	if err != nil || len(list) != 1 || list[0].RefundKobo != nil || list[0].RefundStatus != nil {
		t.Fatalf("list = %+v, err %v: want no refund on an unpaid request", list, err)
	}

	// The refund is the passenger's business, not the driver's.
	driverView, err := s.BookingDetail(ctx, httpx.Identity{UserID: dbtest.One[string](t, pool, `SELECT driver_id FROM trips WHERE id = $1`, tripID), Role: "driver"}, b.ID)
	if err != nil {
		t.Fatal(err)
	}
	if driverView.RefundKobo != nil || driverView.RefundStatus != nil {
		t.Fatalf("the driver sees the refund %v %v", driverView.RefundKobo, driverView.RefundStatus)
	}
}

func TestBookingsShowTheStarsTheCallerGave(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()
	tripID, driver := dbtest.Trip(t, pool, "completed", time.Now().Add(-5*time.Hour))
	b := dbtest.AddBooking(t, pool, tripID, "completed")
	passenger := httpx.Identity{UserID: b.PassengerID, Role: "rider"}
	driverID := httpx.Identity{UserID: driver, Role: "driver"}

	mine := func(who httpx.Identity) *int {
		t.Helper()
		v, err := s.BookingDetail(ctx, who, b.ID)
		if err != nil {
			t.Fatal(err)
		}
		return v.MyRating
	}
	requests := func() *int {
		t.Helper()
		rs, err := s.TripRequests(ctx, driver, tripID)
		if err != nil || len(rs) != 1 {
			t.Fatalf("requests = %+v, err %v", rs, err)
		}
		return rs[0].MyRating
	}
	if mine(passenger) != nil || mine(driverID) != nil || requests() != nil {
		t.Fatal("nobody has rated yet, so my_rating should be null everywhere")
	}

	if err := s.Rate(ctx, passenger, b.ID, 4, "good driver"); err != nil {
		t.Fatal(err)
	}
	if got := mine(passenger); got == nil || *got != 4 {
		t.Fatalf("passenger's my_rating = %v, want 4", got)
	}
	if mine(driverID) != nil || requests() != nil {
		t.Fatal("the passenger's stars must not show up as the driver's own")
	}
	list, err := s.MyBookings(ctx, b.PassengerID)
	if err != nil || len(list) != 1 || list[0].MyRating == nil || *list[0].MyRating != 4 {
		t.Fatalf("list = %+v, err %v: want my_rating 4", list, err)
	}

	if err := s.Rate(ctx, driverID, b.ID, 5, ""); err != nil {
		t.Fatal(err)
	}
	if got := requests(); got == nil || *got != 5 {
		t.Fatalf("driver's my_rating on the requests = %v, want 5", got)
	}
	if got := mine(passenger); got == nil || *got != 4 {
		t.Fatalf("passenger's my_rating changed to %v after the driver rated", got)
	}
}

func TestDriverCardsCarryTheVehicleType(t *testing.T) {
	s, pool, _ := setup(t)
	ctx := context.Background()
	tripID, driver := dbtest.Trip(t, pool, "published", time.Now().Add(24*time.Hour))
	b := dbtest.AddBooking(t, pool, tripID, "pending")

	detail, err := s.Detail(ctx, httpx.Identity{UserID: b.PassengerID, Role: "rider"}, tripID, nil, nil)
	if err != nil || detail.Driver.VehicleType != "car" {
		t.Fatalf("detail driver vehicle type = %q, err %v, want car", detail.Driver.VehicleType, err)
	}
	if _, err := pool.Exec(ctx, `UPDATE drivers SET vehicle_type = 'minibus' WHERE user_id = $1`, driver); err != nil {
		t.Fatal(err)
	}
	detail, err = s.Detail(ctx, httpx.Identity{UserID: b.PassengerID, Role: "rider"}, tripID, nil, nil)
	if err != nil || detail.Driver.VehicleType != "minibus" {
		t.Fatalf("detail driver vehicle type = %q, err %v, want minibus", detail.Driver.VehicleType, err)
	}
	list, err := s.MyBookings(ctx, b.PassengerID)
	if err != nil || len(list) != 1 || list[0].Driver.VehicleType != "minibus" {
		t.Fatalf("booking list = %+v, err %v: want the driver card to say minibus", list, err)
	}
}
