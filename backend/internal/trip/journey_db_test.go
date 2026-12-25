package trip

import (
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strings"
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/auth"
	"github.com/steffqing/the-transporter/backend/internal/money"
	"github.com/steffqing/the-transporter/backend/internal/payment"
	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/mail"
	"github.com/steffqing/the-transporter/backend/internal/platform/secret"
	"github.com/steffqing/the-transporter/backend/internal/pricing"
)

// journey is the API as the apps and the admin site see it: the real trip
// and money handlers on one mux, behind the real token and admin guards,
// over a real database. Routes are planned by bendRouter and payments run
// on the mock bank, so nothing leaves the machine.
type journey struct {
	t      *testing.T
	svc    *Service
	pool   *pgxpool.Pool
	mux    *http.ServeMux
	tokens *auth.Tokens
	money  *money.Service
	ev     *events
}

func newJourney(t *testing.T, accountHolder string) *journey {
	t.Helper()
	pool := dbtest.New(t)
	box, err := secret.New(testKey)
	if err != nil {
		t.Fatal(err)
	}
	tokens := auth.NewTokens("test-secret", 15*time.Minute)
	authSvc := auth.NewService(auth.Config{Secret: "test-secret", OTPTTL: time.Minute, MaxAttempts: 5, RefreshTTL: time.Hour}, pool, tokens, mail.LogSender{})
	// The bank's name enquiry says every account belongs to accountHolder.
	bank := &payment.Mock{Lookup: func(context.Context, string) (string, bool) { return accountHolder, true }}
	m := money.NewService(pool, bank, box)
	ev := &events{}
	rates := pricing.Rates{CommissionPct: 15, MaxKoboPerKm: 15000, NoShowRefundPct: 50}
	s := NewService(Config{PayWindow: 30 * time.Minute, Rates: rates}, pool, m, ev, openGate{}, bendRouter{})
	m.SetBookings(s)
	m.SetNotifier(ev)
	guards := httpx.Guards{
		User:       tokens.Require(),
		Driver:     tokens.Require("driver"),
		Admin:      authSvc.RequireAdmin(httpx.RoleAdmin, httpx.RoleSuperAdmin),
		SuperAdmin: authSvc.RequireAdmin(httpx.RoleSuperAdmin),
	}
	mux := http.NewServeMux()
	NewHandler(s).Routes(mux, guards)
	money.NewHandler(m).Routes(mux, guards)
	return &journey{t: t, svc: s, pool: pool, mux: mux, tokens: tokens, money: m, ev: ev}
}

// call sends a request as userID with a token that says role ("" sends no
// token, as the bank's webhook does) and checks the status code.
func (j *journey) call(userID, role, method, path, body string, want int, what string) *httptest.ResponseRecorder {
	j.t.Helper()
	r := httptest.NewRequest(method, path, strings.NewReader(body))
	if body != "" {
		r.Header.Set("Content-Type", "application/json")
	}
	if userID != "" {
		token, err := j.tokens.IssueAccess(userID, role)
		if err != nil {
			j.t.Fatal(err)
		}
		r.Header.Set("Authorization", "Bearer "+token)
	}
	w := httptest.NewRecorder()
	j.mux.ServeHTTP(w, r)
	if w.Code != want {
		j.t.Fatalf("%s: HTTP %d %s, want %d", what, w.Code, w.Body, want)
	}
	return w
}

func jsonOf[T any](t *testing.T, w *httptest.ResponseRecorder) T {
	t.Helper()
	var v T
	if err := json.Unmarshal(w.Body.Bytes(), &v); err != nil {
		t.Fatalf("%v in %s", err, w.Body)
	}
	return v
}

func toJSON(t *testing.T, v any) string {
	t.Helper()
	b, err := json.Marshal(v)
	if err != nil {
		t.Fatal(err)
	}
	return string(b)
}

// TestATripFromPublishToPayout drives one trip the whole way through the API:
// the driver publishes, a passenger finds it, asks for two seats, is
// approved, pays by bank transfer, boards with their code, the trip
// completes and the driver withdraws the payout, which an admin approves and
// the bank sends. At each step it checks what each person would see, and that
// the wrong person is refused.
func TestATripFromPublishToPayout(t *testing.T) {
	j := newJourney(t, "DELE DRIVER")
	ctx := context.Background()

	driver := dbtest.User(t, j.pool, "Dele Driver")
	dbtest.Driver(t, j.pool, driver)
	if _, err := j.pool.Exec(ctx, `UPDATE users SET role = 'driver' WHERE id = $1`, driver); err != nil {
		t.Fatal(err)
	}
	passenger := dbtest.User(t, j.pool, "Pat Passenger")
	stranger := dbtest.User(t, j.pool, "Sid Stranger")       // another rider
	otherDriver := dbtest.User(t, j.pool, "Odu Otherdriver") // a driver, but not this trip's
	admin := dbtest.User(t, j.pool, "Sam Super")
	if _, err := j.pool.Exec(ctx, `UPDATE users SET admin_role = 'super_admin' WHERE id = $1`, admin); err != nil {
		t.Fatal(err)
	}

	// ---------- publish ----------
	// Kabba to Minna, leaving at 9 AM Lagos time tomorrow; bendRouter plans a
	// 4-hour drive, so it arrives at 1 PM, well before 8 PM.
	from := Place{Name: "Kabba", City: "Kabba", Lat: 7.8287, Lng: 6.0731}
	to := Place{Name: "Minna", City: "Minna", Lat: 9.6139, Lng: 6.5569}
	dep := daytime()
	const contribution = int64(800000) // N8,000 a seat for the whole route
	publish := toJSON(t, PublishInput{From: from, To: to, DepartureAt: dep, Seats: 4, ContributionKobo: contribution, Approval: ApprovalManual})

	j.call(passenger, "rider", "POST", "/v1/trips", publish, http.StatusForbidden, "a rider publishing a trip")
	trip := jsonOf[Trip](t, j.call(driver, "driver", "POST", "/v1/trips", publish, http.StatusCreated, "publishing"))
	if trip.Status != Published || trip.Approval != ApprovalManual || trip.SeatsTotal != 4 || trip.ContributionKobo != contribution ||
		trip.DriverID != driver || len(trip.Stops) != 2 || trip.TotalDistanceM <= 0 {
		t.Fatalf("published trip = %+v", trip)
	}
	if !trip.DepartureAt.Equal(dep) || trip.Stops[1].MinutesAfterStart < 239 || trip.Stops[1].MinutesAfterStart > 241 {
		t.Fatalf("leaves %v and arrives %d minutes later, want %v and about 240", trip.DepartureAt, trip.Stops[1].MinutesAfterStart, dep)
	}
	mine := jsonOf[struct{ Trips []json.RawMessage }](t, j.call(driver, "driver", "GET", "/v1/driver/trips", "", http.StatusOK, "the driver's trips"))
	if len(mine.Trips) != 1 || !strings.Contains(string(mine.Trips[0]), trip.ID) {
		t.Fatalf("driver's trips = %s", mine.Trips)
	}

	// ---------- search ----------
	// A pickup a quarter of the way along the route and a drop-off three
	// quarters along, both on the road (bendRouter bends at the midpoint).
	midLat, midLng := (from.Lat+to.Lat)/2+0.005, (from.Lng+to.Lng)/2
	boardLat, boardLng := (from.Lat+midLat)/2, (from.Lng+midLng)/2
	alightLat, alightLng := (midLat+to.Lat)/2, (midLng+to.Lng)/2
	searchQuery := url.Values{
		"from_city": {"Zariagi"}, "to_city": {"Lapai"}, "date": {dep.In(lagos).Format("2006-01-02")}, "seats": {"2"},
		"from_lat": {fmt.Sprint(boardLat)}, "from_lng": {fmt.Sprint(boardLng)},
		"to_lat": {fmt.Sprint(alightLat)}, "to_lng": {fmt.Sprint(alightLng)},
	}.Encode()
	search := func(who string) []Result {
		t.Helper()
		return jsonOf[struct{ Results []Result }](t, j.call(who, "rider", "GET", "/v1/trips/search?"+searchQuery, "", http.StatusOK, "search")).Results
	}
	found := search(passenger)
	if len(found) != 1 || found[0].TripID != trip.ID {
		t.Fatalf("search = %+v, want the published trip", found)
	}
	match := found[0]
	boardM, alightM := match.Board.DistanceFromStart, match.Alight.DistanceFromStart
	price := pricing.SegmentFare(contribution, alightM-boardM, trip.TotalDistanceM, 1)
	if match.SeatsLeft != 4 || match.PriceKobo != price || match.Approval != ApprovalManual ||
		boardM <= 0 || alightM <= boardM || alightM >= trip.TotalDistanceM || match.Driver.UserID != driver {
		t.Fatalf("search result = %+v, want 4 seats at %d a seat between %d and %d", match, price, boardM, alightM)
	}
	if got := search(driver); len(got) != 0 {
		t.Fatalf("the driver found their own trip: %+v", got)
	}

	// The trip page for that stretch says the same.
	detail := jsonOf[Detail](t, j.call(passenger, "rider", "GET", fmt.Sprintf("/v1/trips/%s?board_m=%d&alight_m=%d", trip.ID, boardM, alightM), "",
		http.StatusOK, "trip detail"))
	if detail.Segment == nil || detail.Segment.SeatsLeft != 4 || detail.Segment.PriceKobo != price || detail.Location != nil {
		t.Fatalf("trip detail segment = %+v, location = %+v", detail.Segment, detail.Location)
	}

	// ---------- request ----------
	request := toJSON(t, RequestInput{BoardM: boardM, AlightM: alightM, BoardName: "Zariagi", AlightName: "Lapai", Seats: 2})
	j.call(driver, "driver", "POST", "/v1/trips/"+trip.ID+"/bookings", request, http.StatusBadRequest, "the driver booking their own trip")
	booking := jsonOf[Booking](t, j.call(passenger, "rider", "POST", "/v1/trips/"+trip.ID+"/bookings", request, http.StatusCreated, "requesting seats"))
	fare := price * 2
	if booking.Status != Pending || booking.Seats != 2 || booking.AmountKobo != fare || booking.BoardingCode != "" || booking.PayBy != nil ||
		booking.PassengerID != passenger || booking.BoardName != "Zariagi" || booking.AlightName != "Lapai" {
		t.Fatalf("new request = %+v, want pending, 2 seats for %d and no code yet", booking, fare)
	}
	if !j.ev.got(driver, "booking.requested") {
		t.Fatal("the driver should be told about the request")
	}
	bookingPath := "/v1/bookings/" + booking.ID

	// A pending request holds no seat, and can't be paid yet.
	if got := search(stranger); len(got) != 1 || got[0].SeatsLeft != 4 {
		t.Fatalf("seats left while the request is pending: %+v, want 4", got)
	}
	j.call(passenger, "rider", "POST", bookingPath+"/pay", "", http.StatusConflict, "paying before approval")

	// The driver's request list shows who asked, without any code.
	type requests struct{ Bookings []RequestView }
	reqs := jsonOf[requests](t, j.call(driver, "driver", "GET", "/v1/trips/"+trip.ID+"/bookings", "", http.StatusOK, "the driver's requests")).Bookings
	if len(reqs) != 1 || reqs[0].ID != booking.ID || reqs[0].Status != Pending || reqs[0].PassengerName == "" || reqs[0].BoardingCode != "" ||
		reqs[0].Board.DistanceFromStart != boardM || reqs[0].Alight.DistanceFromStart != alightM {
		t.Fatalf("driver's requests = %+v", reqs)
	}
	j.call(otherDriver, "driver", "GET", "/v1/trips/"+trip.ID+"/bookings", "", http.StatusNotFound, "another driver reading the requests")

	// ---------- approve ----------
	// The passenger can't approve their own request, whatever their token says,
	// and neither can a driver of another trip.
	j.call(passenger, "rider", "POST", bookingPath+"/approve", "", http.StatusForbidden, "the passenger approving their own request")
	j.call(passenger, "driver", "POST", bookingPath+"/approve", "", http.StatusNotFound, "the passenger with a driver token approving their own request")
	j.call(otherDriver, "driver", "POST", bookingPath+"/approve", "", http.StatusNotFound, "another driver approving the request")
	if got := bookingStatus(t, j.pool, booking.ID); got != string(Pending) {
		t.Fatalf("after the refused approvals the booking is %s, want pending", got)
	}

	approved := jsonOf[Booking](t, j.call(driver, "driver", "POST", bookingPath+"/approve", "", http.StatusOK, "approving"))
	if approved.Status != Approved || approved.PayBy == nil || approved.BoardingCode != "" {
		t.Fatalf("approved booking as the driver sees it = %+v, want approved with pay_by and no code", approved)
	}
	if wait := time.Until(*approved.PayBy); wait < 25*time.Minute || wait > 31*time.Minute {
		t.Fatalf("pay_by is %v away, want the 30-minute payment window", wait)
	}
	if !j.ev.got(passenger, "booking.approved") {
		t.Fatal("the passenger should be told they were approved")
	}
	j.call(driver, "driver", "POST", bookingPath+"/approve", "", http.StatusConflict, "approving twice")

	// The seats are held now.
	if got := search(stranger); len(got) != 1 || got[0].SeatsLeft != 2 {
		t.Fatalf("seats left after approval: %+v, want 2", got)
	}

	// The passenger sees the approval, the deadline and their boarding code.
	view := func(who, role string) PassengerBooking {
		t.Helper()
		return jsonOf[PassengerBooking](t, j.call(who, role, "GET", bookingPath, "", http.StatusOK, "reading the booking"))
	}
	pv := view(passenger, "rider")
	code := pv.BoardingCode
	if pv.Status != Approved || pv.PayBy == nil || len(code) != 4 || strings.Trim(code, "0123456789") != "" ||
		pv.Trip != Published || pv.AmountKobo != fare || pv.Driver.UserID != driver || pv.RefundKobo != nil {
		t.Fatalf("passenger's approved booking = %+v", pv)
	}
	j.call(stranger, "rider", "GET", bookingPath, "", http.StatusNotFound, "a stranger reading the booking")

	// ---------- pay ----------
	type payReply struct {
		Booking Booking                   `json:"booking"`
		PayTo   payment.CollectionAccount `json:"pay_to"`
	}
	j.call(stranger, "rider", "POST", bookingPath+"/pay", "", http.StatusNotFound, "a stranger asking to pay for the booking")
	pay := jsonOf[payReply](t, j.call(passenger, "rider", "POST", bookingPath+"/pay", "", http.StatusOK, "asking where to pay"))
	acct := pay.PayTo.AccountNumber
	if len(acct) != 10 || pay.PayTo.AmountKobo != fare || pay.PayTo.ReceivedKobo != 0 || pay.PayTo.BankName == "" ||
		!pay.PayTo.ExpiresAt.Equal(*approved.PayBy) {
		t.Fatalf("pay to = %+v, want a 10-digit account for %d, nothing received, open until %v", pay.PayTo, fare, *approved.PayBy)
	}

	// The bank reports transfers into that account. A short first transfer
	// is held; the seat isn't confirmed yet.
	deposit := func(txn string, kobo int64) {
		t.Helper()
		body := fmt.Sprintf(`{"txn_id":%q,"account_number":%q,"amount_kobo":%d}`, txn, acct, kobo)
		j.call("", "", "POST", "/v1/webhooks/payments", body, http.StatusOK, "the bank's webhook for "+txn)
	}
	const short = int64(50000)
	deposit("txn-1", fare-short)
	if got := bookingStatus(t, j.pool, booking.ID); got != string(Approved) {
		t.Fatalf("after a short transfer the booking is %s, want approved", got)
	}
	again := jsonOf[payReply](t, j.call(passenger, "rider", "POST", bookingPath+"/pay", "", http.StatusOK, "asking where to pay again"))
	if again.PayTo.AccountNumber != acct || again.PayTo.ReceivedKobo != fare-short {
		t.Fatalf("second look at the account = %+v, want the same account with %d received", again.PayTo, fare-short)
	}

	// The rest arrives in time: the seat is confirmed. The same webhook again
	// changes nothing.
	deposit("txn-2", short)
	deposit("txn-2", short)
	if got := bookingStatus(t, j.pool, booking.ID); got != string(Confirmed) {
		t.Fatalf("after the full amount the booking is %s, want confirmed", got)
	}
	if got := dbtest.One[string](t, j.pool, `SELECT status FROM payments WHERE booking_id = $1`, booking.ID); got != "paid" {
		t.Fatalf("payment is %s, want paid", got)
	}
	if got := dbtest.One[int64](t, j.pool, `SELECT received_kobo FROM payments WHERE booking_id = $1`, booking.ID); got != fare {
		t.Fatalf("payment received %d, want exactly %d (the repeated webhook must not count)", got, fare)
	}
	if got := transferTo(t, j.pool, passenger, "refund"); got != 0 {
		t.Fatalf("passenger is owed a refund of %d after paying exactly the fare", got)
	}
	if !j.ev.got(passenger, "booking.confirmed") || !j.ev.got(driver, "booking.confirmed") {
		t.Fatal("passenger and driver should both be told the seat is confirmed")
	}
	j.call(passenger, "rider", "POST", bookingPath+"/pay", "", http.StatusConflict, "paying for a confirmed booking")

	pv = view(passenger, "rider")
	if pv.Status != Confirmed || pv.BoardingCode != code || pv.BoardedAt != nil || pv.Trip != Published ||
		pv.CancelRefundKobo == nil || *pv.CancelRefundKobo != fare {
		t.Fatalf("passenger's confirmed booking = %+v, want confirmed, the same code, and a full refund if cancelled", pv)
	}
	if dv := view(driver, "driver"); dv.Status != Confirmed || dv.BoardingCode != "" || dv.CancelRefundKobo != nil {
		t.Fatalf("driver's view of the booking = %+v, want confirmed and no code", dv)
	}
	if got := search(stranger); len(got) != 1 || got[0].SeatsLeft != 2 {
		t.Fatalf("seats left after payment: %+v, want 2", got)
	}

	// ---------- start ----------
	j.call(driver, "driver", "POST", "/v1/trips/"+trip.ID+"/start", "", http.StatusConflict, "starting a day early")
	// The day of the trip comes: move the trip and the booking's planned
	// times so departure is in an hour.
	shift := time.Until(dep) - time.Hour
	if _, err := j.pool.Exec(ctx, `UPDATE trips SET departure_at = departure_at - make_interval(secs => $2) WHERE id = $1`,
		trip.ID, shift.Seconds()); err != nil {
		t.Fatal(err)
	}
	if _, err := j.pool.Exec(ctx, `UPDATE bookings SET board_at = board_at - make_interval(secs => $2), alight_at = alight_at - make_interval(secs => $2)
		WHERE trip_id = $1`, trip.ID, shift.Seconds()); err != nil {
		t.Fatal(err)
	}

	j.call(passenger, "rider", "POST", "/v1/trips/"+trip.ID+"/start", "", http.StatusForbidden, "the passenger starting the trip")
	j.call(otherDriver, "driver", "POST", "/v1/trips/"+trip.ID+"/start", "", http.StatusNotFound, "another driver starting the trip")
	j.call(passenger, "rider", "POST", bookingPath+"/board", toJSON(t, map[string]string{"code": code}), http.StatusForbidden,
		"the passenger boarding themselves")
	j.call(driver, "driver", "POST", bookingPath+"/board", toJSON(t, map[string]string{"code": code}), http.StatusConflict,
		"boarding before the trip starts")

	started := jsonOf[Trip](t, j.call(driver, "driver", "POST", "/v1/trips/"+trip.ID+"/start", "", http.StatusOK, "starting"))
	if started.Status != InProgress {
		t.Fatalf("started trip is %s, want in_progress", started.Status)
	}
	if !j.ev.got(passenger, "trip.started") {
		t.Fatal("the confirmed passenger should be told the trip started")
	}
	if pv = view(passenger, "rider"); pv.Status != Confirmed || pv.Trip != InProgress || pv.BoardingCode != code || pv.CancelRefundKobo != nil {
		t.Fatalf("passenger's booking once the trip is on the road = %+v", pv)
	}
	if got := search(stranger); len(got) != 0 {
		t.Fatalf("a trip on the road is still in search: %+v", got)
	}

	// ---------- board ----------
	wrong := "0000"
	if code == wrong {
		wrong = "1111"
	}
	j.call(passenger, "driver", "POST", bookingPath+"/board", toJSON(t, map[string]string{"code": code}), http.StatusNotFound,
		"the passenger with a driver token boarding themselves")
	j.call(otherDriver, "driver", "POST", bookingPath+"/board", toJSON(t, map[string]string{"code": code}), http.StatusNotFound,
		"another driver boarding the passenger")
	j.call(driver, "driver", "POST", bookingPath+"/board", toJSON(t, map[string]string{"code": wrong}), http.StatusBadRequest, "a wrong code")
	if pv = view(passenger, "rider"); pv.BoardedAt != nil {
		t.Fatal("a wrong code boarded the passenger")
	}
	boarded := jsonOf[Booking](t, j.call(driver, "driver", "POST", bookingPath+"/board", toJSON(t, map[string]string{"code": code}),
		http.StatusOK, "boarding with the passenger's code"))
	if boarded.BoardedAt == nil || boarded.BoardingCode != "" || boarded.Status != Confirmed {
		t.Fatalf("boarded booking as the driver sees it = %+v, want boarded_at and no code", boarded)
	}
	if !j.ev.got(passenger, "booking.boarded") {
		t.Fatal("the passenger should be told they are on board")
	}
	if pv = view(passenger, "rider"); pv.BoardedAt == nil || pv.Status != Confirmed {
		t.Fatalf("passenger's booking after boarding = %+v, want on board", pv)
	}

	// ---------- complete ----------
	j.call(passenger, "rider", "POST", "/v1/trips/"+trip.ID+"/complete", "", http.StatusForbidden, "the passenger completing the trip")
	j.call(otherDriver, "driver", "POST", "/v1/trips/"+trip.ID+"/complete", "", http.StatusNotFound, "another driver completing the trip")
	done := jsonOf[Trip](t, j.call(driver, "driver", "POST", "/v1/trips/"+trip.ID+"/complete", "", http.StatusOK, "completing"))
	if done.Status != TripDone {
		t.Fatalf("completed trip is %s", done.Status)
	}
	j.call(driver, "driver", "POST", "/v1/trips/"+trip.ID+"/complete", "", http.StatusConflict, "completing twice")
	if !j.ev.got(passenger, "trip.completed") {
		t.Fatal("the passenger should be told the trip is over")
	}
	pv = view(passenger, "rider")
	if pv.Status != Completed || pv.Trip != TripDone || pv.BoardedAt == nil || pv.RefundKobo != nil || pv.CancelRefundKobo != nil {
		t.Fatalf("passenger's completed booking = %+v, want completed with nothing refunded", pv)
	}
	myBookings := jsonOf[struct{ Bookings []PassengerBooking }](t, j.call(passenger, "rider", "GET", "/v1/bookings", "", http.StatusOK, "my bookings")).Bookings
	if len(myBookings) != 1 || myBookings[0].ID != booking.ID || myBookings[0].Status != Completed || myBookings[0].Board.Name != "Zariagi" {
		t.Fatalf("passenger's bookings = %+v", myBookings)
	}

	// The driver is owed one payout for the trip: the fare less 15%.
	want := fare - fare*15/100 // commission rounds down
	if got := transferTo(t, j.pool, driver, "payout"); got != want {
		t.Fatalf("driver's payout = %d, want %d (%d less 15%%)", got, want, fare)
	}
	if got := transferTo(t, j.pool, passenger, "refund"); got != 0 {
		t.Fatalf("a passenger who rode was refunded %d", got)
	}
	type transfers struct{ Transfers []money.Transfer }
	myMoney := func() []money.Transfer {
		t.Helper()
		return jsonOf[transfers](t, j.call(driver, "driver", "GET", "/v1/me/transfers", "", http.StatusOK, "the driver's money")).Transfers
	}
	owed := myMoney()
	if len(owed) != 1 || owed[0].Kind != "payout" || owed[0].AmountKobo != want || owed[0].Status != "ready" ||
		owed[0].TripID == nil || *owed[0].TripID != trip.ID || owed[0].SentAt != nil {
		t.Fatalf("driver's transfers = %+v, want one ready payout of %d for the trip", owed, want)
	}
	if got := jsonOf[transfers](t, j.call(passenger, "rider", "GET", "/v1/me/transfers", "", http.StatusOK, "the passenger's money")).Transfers; len(got) != 0 {
		t.Fatalf("passenger's transfers = %+v, want none", got)
	}

	// ---------- payout ----------
	// Nothing goes out by itself: the driver withdraws to their own account,
	// and an admin approves it.
	j.call(driver, "driver", "POST", "/v1/me/transfers/withdraw", "", http.StatusConflict, "withdrawing with no bank account")
	j.call(driver, "driver", "PUT", "/v1/me/bank-account", `{"bank_code":"058","account_number":"2048163264"}`, http.StatusOK, "saving a bank account")
	j.call(passenger, "rider", "POST", "/v1/me/transfers/withdraw", "", http.StatusConflict, "the passenger withdrawing the driver's money")
	withdrawn := jsonOf[struct {
		WithdrawnKobo int64 `json:"withdrawn_kobo"`
	}](t, j.call(driver, "driver", "POST", "/v1/me/transfers/withdraw", "", http.StatusOK, "withdrawing"))
	if withdrawn.WithdrawnKobo != want {
		t.Fatalf("withdrew %d, want %d", withdrawn.WithdrawnKobo, want)
	}
	if got := myMoney(); len(got) != 1 || got[0].Status != "requested" {
		t.Fatalf("driver's transfers after withdrawing = %+v, want requested", got)
	}
	j.call(driver, "driver", "POST", "/v1/me/transfers/withdraw", "", http.StatusConflict, "withdrawing twice")

	j.call(driver, "driver", "GET", "/v1/admin/withdrawals", "", http.StatusForbidden, "the driver opening the admin withdrawals")
	waiting := jsonOf[struct{ Withdrawals []money.Withdrawal }](t, j.call(admin, "rider", "GET", "/v1/admin/withdrawals", "", http.StatusOK,
		"the admin's withdrawals")).Withdrawals
	if len(waiting) != 1 || waiting[0].UserID != driver || waiting[0].TotalKobo != want || len(waiting[0].Items) != 1 ||
		waiting[0].Items[0].Kind != "payout" || waiting[0].Items[0].FareKobo == nil || *waiting[0].Items[0].FareKobo != fare ||
		waiting[0].Last4 == nil || *waiting[0].Last4 != "3264" || waiting[0].AccountUpdatedAt == nil {
		t.Fatalf("withdrawals waiting = %+v, want the driver's payout of %d from a fare of %d", waiting, want, fare)
	}
	approve := toJSON(t, map[string]any{"transfer_ids": []int64{waiting[0].Items[0].ID}, "account_updated_at": waiting[0].AccountUpdatedAt})
	j.call(driver, "driver", "POST", "/v1/admin/withdrawals/"+driver+"/approve", approve, http.StatusForbidden, "the driver approving their own withdrawal")
	j.call(admin, "rider", "POST", "/v1/admin/withdrawals/"+driver+"/approve", approve, http.StatusOK, "approving the withdrawal")

	// The approval sends in the background; the worker's sweep sends too.
	// Either way it goes once, under the payout's own reference.
	j.money.SendQueued(ctx)
	ref := "payout:trip:" + trip.ID
	deadline := time.Now().Add(10 * time.Second)
	for dbtest.One[string](t, j.pool, `SELECT status FROM transfers WHERE reference = $1`, ref) != "sent" {
		if time.Now().After(deadline) {
			t.Fatal("the approved payout was never sent")
		}
		time.Sleep(50 * time.Millisecond)
	}
	if got := dbtest.One[string](t, j.pool, `SELECT provider_ref FROM transfers WHERE reference = $1`, ref); got != "mock-"+ref {
		t.Fatalf("bank reference = %q, want %q", got, "mock-"+ref)
	}
	if got := dbtest.One[string](t, j.pool, `SELECT approved_by::text FROM transfers WHERE reference = $1`, ref); got != admin {
		t.Fatalf("approved by %s, want the admin %s", got, admin)
	}
	paidOut := myMoney()
	if len(paidOut) != 1 || paidOut[0].Status != "sent" || paidOut[0].SentAt == nil || paidOut[0].AmountKobo != want {
		t.Fatalf("driver's transfers after the bank sent it = %+v, want one sent payout of %d", paidOut, want)
	}
	if !j.ev.got(driver, "withdrawal.sent") {
		t.Fatal("the driver should be told the money was sent")
	}
	if got := jsonOf[struct{ Withdrawals []money.Withdrawal }](t, j.call(admin, "rider", "GET", "/v1/admin/withdrawals", "", http.StatusOK,
		"the admin's withdrawals afterwards")).Withdrawals; len(got) != 0 {
		t.Fatalf("withdrawals still waiting: %+v", got)
	}
}
