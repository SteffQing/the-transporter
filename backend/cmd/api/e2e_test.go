package main

import (
	"bytes"
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"log/slog"
	"mime/multipart"
	"net"
	"net/http"
	"net/http/httptest"
	"net/url"
	"os"
	"path/filepath"
	"regexp"
	"slices"
	"strconv"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/coder/websocket"
	"github.com/coder/websocket/wsjson"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
)

// TestTheWholeFlow starts the real server, wired by run, and goes from sign-up
// to payout over HTTP the way the apps and the admin site do: two passengers, a
// driver who has to pass their checks, and an admin. Nothing is seeded and no
// guard is replaced. The maps are a local stand-in, the bank is the mock and
// sign-in codes are read from the log, so nothing leaves the machine.
//
// Trips only leave in daylight and start near their time, so the trip's clock is
// moved in the database (shift). That is the only step a person couldn't do.
func TestTheWholeFlow(t *testing.T) {
	f := startServer(t)

	// ---------- sign up ----------
	rider := f.signUp("Ada Grace Okafor", "+2348061234567")
	driver := f.signUp("Musa Ibrahim Bello", "+2348031234567")
	second := f.signUp("Tunde Samuel Ade", "+2348091234567")
	admin := f.signUp("Sam Admin", "+2347011234567")
	f.do(admin, "GET", "/v1/admin/checks", nil, 403, "the admin site before being an admin")
	f.exec(`UPDATE users SET admin_role = 'super_admin' WHERE id = $1`, admin.ID)

	// ---------- the driver's checks ----------
	lagos, err := time.LoadLocation("Africa/Lagos")
	if err != nil {
		t.Fatal(err)
	}
	now := time.Now().In(lagos)
	nine := time.Date(now.Year(), now.Month(), now.Day()+1, 9, 0, 0, 0, lagos)
	trip := func(change func(m obj)) obj {
		m := obj{"from": place("Lokoja", lokoja), "to": place("Abuja", abuja), "departure_at": nine, "seats": 3,
			"contribution_kobo": 800000, "approval": "manual"}
		if change != nil {
			change(m)
		}
		return m
	}
	car := obj{"vehicle_make": "Toyota", "vehicle_model": "Corolla", "vehicle_color": "Silver", "plate_number": "abj-123xy", "seats": 6, "vehicle_type": "car"}
	f.do(driver, "POST", "/v1/trips", trip(nil), 403, "publishing as a rider")
	f.do(driver, "POST", "/v1/driver/apply", car, 400, "six seats in a car")
	car["seats"] = 4
	f.do(driver, "POST", "/v1/driver/apply", car, 202, "adding a car")
	f.refresh(driver)

	const nin = "12345678901"
	idFiles := []string{"nin_slip", "selfie"}
	carFiles := []string{"photo_front", "photo_back", "photo_side", "photo_interior", "insurance_certificate", "ownership_proof"}
	send := func(kind string, files []string, fields map[string]string, want int, what string) int64 {
		t.Helper()
		return int64(num(f.do(driver, "POST", "/v1/verification/"+kind, upload(t, files, fields), want, what)["id"]))
	}
	send("nin", idFiles, map[string]string{"nin": nin}, 403, "an ID check before accepting the notices")
	f.accept(driver, "privacy_notice")
	f.accept(driver, "identity_check")
	f.do(driver, "POST", "/v1/trips", trip(nil), 403, "publishing before any check")

	first := send("nin", idFiles, map[string]string{"nin": nin}, 201, "sending an ID")
	send("nin", idFiles, map[string]string{"nin": nin}, 409, "sending it again while it waits")
	queue := list(f.do(admin, "GET", "/v1/admin/checks", nil, 200, "the review queue")["checks"])
	if len(queue) != 1 || queue[0]["nin"] != nin {
		t.Fatalf("review queue = %v, want the one ID check with its NIN", queue)
	}
	decide := func(who *person, id int64, verb string, body any, want int) {
		t.Helper()
		f.do(who, "POST", fmt.Sprintf("/v1/admin/checks/%d/%s", id, verb), body, want, verb+" a check")
	}
	decide(admin, first, "reject", obj{}, 400)
	decide(admin, first, "reject", obj{"note": "The slip is blurred"}, 200)
	if c := list(f.do(driver, "GET", "/v1/verification", nil, 200, "their checks")["checks"]); c[0]["status"] != "rejected" || c[0]["note"] != "The slip is blurred" {
		t.Fatalf("rejected check = %v", c)
	}
	f.told(driver, "check.nin_rejected")

	again := send("nin", idFiles, map[string]string{"nin": nin}, 201, "sending the ID again")
	licence := send("licence", []string{"licence_photo"}, map[string]string{"licence_number": "ABC12345AA01", "date_of_birth": "1988-04-02"}, 201, "sending a licence")
	send("vehicle", carFiles[:4], map[string]string{"plate_number": "ABJ-123XY"}, 400, "vehicle papers without insurance")
	papers := send("vehicle", carFiles, map[string]string{"plate_number": "ABJ-123XY"}, 201, "sending vehicle papers")
	decide(driver, again, "approve", nil, 403)
	decide(admin, again, "approve", nil, 200)
	decide(admin, licence, "approve", nil, 200)
	f.told(driver, "check.nin_approved")
	f.told(driver, "check.licence_approved")
	f.do(driver, "POST", "/v1/trips", trip(nil), 403, "publishing with the vehicle unchecked")
	decide(admin, papers, "approve", nil, 200)
	f.told(driver, "driver.approved")
	if d := f.do(driver, "GET", "/v1/driver/me", nil, 200, "the driver profile")["driver"].(obj); d["status"] != "approved" {
		t.Fatalf("driver after three passed checks = %v", d)
	}
	// Identity papers go once decided; only the car's photos stay.
	for id, want := range map[int64]int{first: 0, again: 0, licence: 0, papers: 4} {
		left, _ := filepath.Glob(filepath.Join(f.uploads, strconv.FormatInt(id, 10), "*"))
		if len(left) != want {
			t.Errorf("check %d still has %v on disk, want %d files", id, left, want)
		}
	}

	// ---------- publish ----------
	find := func(who *person, name string) obj {
		t.Helper()
		ps := list(f.do(who, "GET", "/v1/places/search?q="+name, nil, 200, "searching for "+name)["results"])
		if len(ps) == 0 || ps[0]["name"] != name {
			t.Fatalf("places for %s = %v", name, ps)
		}
		return ps[0]
	}
	find(driver, "Lokoja")
	f.do(driver, "POST", "/v1/trips", trip(func(m obj) { m["departure_at"] = nine.Add(12 * time.Hour) }), 400, "leaving at 9 PM")
	f.do(driver, "POST", "/v1/trips", trip(func(m obj) { m["contribution_kobo"] = 10_000_000 }), 400, "charging ₦100,000 a seat")
	tripID := str(f.do(driver, "POST", "/v1/trips", trip(nil), 201, "publishing")["id"])
	tripPath := "/v1/trips/" + tripID

	// ---------- search and book ----------
	stop := find(rider, "Gwagwalada")
	search := func(who *person, day time.Time) []obj {
		t.Helper()
		q := url.Values{"from_city": {"Lokoja"}, "to_city": {"Gwagwalada"}, "date": {day.In(lagos).Format(time.DateOnly)}, "seats": {"1"},
			"from_lat": {fmt.Sprint(lokoja[0])}, "from_lng": {fmt.Sprint(lokoja[1])}, "to_lat": {fmt.Sprint(stop["lat"])}, "to_lng": {fmt.Sprint(stop["lng"])}}
		return list(f.do(who, "GET", "/v1/trips/search?"+q.Encode(), nil, 200, "searching for a trip")["results"])
	}
	found := search(rider, nine)
	if len(found) != 1 || found[0]["trip_id"] != tripID || num(found[0]["seats_left"]) != 3 {
		t.Fatalf("search = %v, want the trip with 3 seats", found)
	}
	price := int64(num(found[0]["price_kobo"]))
	if price <= 0 || price >= 800000 {
		t.Fatalf("part of the route costs %d, want less than the whole", price)
	}
	if own := search(driver, nine); len(own) != 0 {
		t.Fatalf("the driver found their own trip: %v", own)
	}
	ask := func(seats int) obj {
		return obj{"board_m": found[0]["board"].(obj)["distance_from_start_m"], "alight_m": found[0]["alight"].(obj)["distance_from_start_m"],
			"board_name": "Lokoja", "alight_name": "Gwagwalada", "seats": seats}
	}
	f.do(rider, "POST", tripPath+"/bookings", ask(2), 403, "booking before the privacy notice")
	f.accept(rider, "privacy_notice")
	f.accept(second, "privacy_notice")
	f.do(driver, "POST", tripPath+"/bookings", ask(1), 400, "booking their own trip")
	f.do(rider, "POST", tripPath+"/bookings", ask(4), 400, "four seats on a three-seat trip")
	riderLive, driverLive := f.listen(rider), f.listen(driver)

	booking := f.do(rider, "POST", tripPath+"/bookings", ask(2), 201, "requesting two seats")
	bookingPath, fare := "/v1/bookings/"+str(booking["id"]), int64(num(booking["amount_kobo"]))
	if booking["status"] != "pending" || fare != 2*price || booking["boarding_code"] != nil {
		t.Fatalf("new request = %v, want pending for %d and no code", booking, 2*price)
	}
	driverLive.hears("booking.requested")
	f.do(rider, "POST", tripPath+"/bookings", ask(1), 409, "requesting twice")
	f.do(rider, "POST", bookingPath+"/pay", nil, 409, "paying before approval")
	f.do(second, "POST", bookingPath+"/approve", nil, 403, "another passenger approving")
	f.do(driver, "POST", bookingPath+"/approve", nil, 200, "approving")
	riderLive.hears("booking.approved")
	f.do(second, "POST", tripPath+"/bookings", ask(2), 409, "two seats when one is left")

	// ---------- pay ----------
	account := func(who *person, path string) string {
		t.Helper()
		return str(f.do(who, "POST", path+"/pay", nil, 200, "asking where to pay")["pay_to"].(obj)["account_number"])
	}
	deposit := func(txn, acct string, kobo int64) {
		t.Helper()
		f.do(nil, "POST", "/v1/webhooks/payments", obj{"txn_id": txn, "account_number": acct, "amount_kobo": kobo}, 200, "the bank's webhook "+txn)
	}
	view := func(who *person, path string) obj {
		t.Helper()
		return f.do(who, "GET", path, nil, 200, "reading a booking")
	}
	acct := account(rider, bookingPath)
	deposit("t1", acct, fare/2)
	deposit("t1", acct, fare/2)
	if b := view(rider, bookingPath); b["status"] != "approved" {
		t.Fatalf("half the money, reported twice, made the booking %v", b["status"])
	}
	deposit("t2", acct, fare-fare/2)
	riderLive.hears("booking.confirmed")
	paid := view(rider, bookingPath)
	code := str(paid["boarding_code"])
	if paid["status"] != "confirmed" || len(code) != 4 {
		t.Fatalf("paid booking = %v", paid)
	}
	if b := view(driver, bookingPath); b["boarding_code"] != nil {
		t.Fatal("the driver can read the boarding code")
	}

	other := f.do(second, "POST", tripPath+"/bookings", ask(1), 201, "requesting the last seat")
	otherPath := "/v1/bookings/" + str(other["id"])
	f.do(driver, "POST", otherPath+"/approve", nil, 200, "approving the second passenger")
	deposit("t3", account(second, otherPath), price)
	// 12 hours away: inside the 24-hour rule whatever time this runs, and too early to start.
	f.shift(tripID, 12*time.Hour)
	refund := int64(num(view(second, otherPath)["cancel_refund_kobo"]))
	if refund != price*75/100 {
		t.Fatalf("cancelling now gives back %d of %d, want 75%%", refund, price)
	}
	f.do(second, "POST", otherPath+"/cancel", obj{"refund_kobo": refund}, 200, "cancelling late")
	if r := search(rider, time.Now().Add(12*time.Hour)); len(r) != 1 || num(r[0]["seats_left"]) != 1 {
		t.Fatalf("search after the cancellation = %v, want one seat back", r)
	}

	// ---------- the trip ----------
	link := "/v1/share/" + str(f.do(rider, "POST", bookingPath+"/share", nil, 200, "sharing the trip")["token"])
	shared := func(want string) obj {
		t.Helper()
		s := f.do(nil, "GET", link, nil, 200, "opening the shared link")
		if s["status"] != want {
			t.Fatalf("shared link says %v, want %s", s["status"], want)
		}
		return s
	}
	shared("not_left")
	f.do(driver, "POST", tripPath+"/start", nil, 409, "starting 12 hours early")
	f.do(driver, "POST", bookingPath+"/board", obj{"code": code}, 409, "boarding before the start")
	f.shift(tripID, 5*time.Minute)
	f.do(driver, "POST", tripPath+"/start", nil, 200, "starting")
	riderLive.hears("trip.started")
	f.do(second, "POST", tripPath+"/bookings", ask(1), 409, "booking a trip on the road")
	driverLive.say(obj{"type": "location", "lat": lokoja[0], "lng": lokoja[1]})
	riderLive.hears("trip.location")
	if s := shared("to_pickup"); s["location"] == nil {
		t.Fatal("the shared link doesn't show the car")
	}
	wrong := "0000"
	if code == wrong {
		wrong = "0001"
	}
	f.do(driver, "POST", bookingPath+"/board", obj{"code": wrong}, 400, "a wrong boarding code")
	f.do(driver, "POST", bookingPath+"/no-show", nil, 409, "reporting a no-show early")
	f.do(driver, "POST", bookingPath+"/board", obj{"code": code}, 200, "boarding")
	riderLive.hears("booking.boarded")
	shared("on_board")
	f.do(rider, "POST", bookingPath+"/cancel", obj{}, 409, "cancelling on the road")
	f.do(rider, "POST", bookingPath+"/rating", obj{"stars": 5}, 409, "rating before the end")
	f.do(driver, "POST", tripPath+"/complete", nil, 200, "completing")
	riderLive.hears("trip.completed")
	f.do(driver, "POST", tripPath+"/complete", nil, 409, "completing twice")
	f.do(nil, "GET", link, nil, 410, "the shared link after the trip")
	f.do(rider, "POST", bookingPath+"/rating", obj{"stars": 5}, 201, "rating the driver")
	f.do(rider, "POST", bookingPath+"/rating", obj{"stars": 1}, 409, "rating twice")
	f.do(driver, "POST", bookingPath+"/rating", obj{"stars": 4}, 201, "rating the passenger")

	// ---------- payout and refund ----------
	fee := price - refund
	payout := (fare - fare*5/100) + (fee - fee*5/100)
	money := func(who *person, want int64, status string) {
		t.Helper()
		ts := list(f.do(who, "GET", "/v1/me/transfers", nil, 200, "their money")["transfers"])
		if len(ts) != 1 || int64(num(ts[0]["amount_kobo"])) != want || ts[0]["status"] != status {
			t.Fatalf("transfers = %v, want one of %d, %s", ts, want, status)
		}
	}
	bank := func(phone string) obj { return obj{"bank_code": "999992", "account_number": phone[4:]} }
	money(driver, payout, "ready")
	f.do(driver, "POST", "/v1/me/transfers/withdraw", nil, 409, "withdrawing with no bank account")
	f.do(driver, "PUT", "/v1/me/bank-account", bank(rider.Phone), 422, "someone else's bank account")
	f.do(driver, "PUT", "/v1/me/bank-account", bank(driver.Phone), 200, "their own bank account")
	f.do(driver, "POST", "/v1/me/transfers/withdraw", nil, 200, "withdrawing")
	f.do(driver, "POST", "/v1/me/transfers/withdraw", nil, 409, "withdrawing twice")
	f.do(second, "PUT", "/v1/me/bank-account", bank(second.Phone), 200, "the second passenger's bank account")
	f.do(second, "POST", "/v1/me/transfers/withdraw", nil, 200, "withdrawing the refund")

	waiting := list(f.do(admin, "GET", "/v1/admin/withdrawals", nil, 200, "the withdrawals")["withdrawals"])
	if len(waiting) != 2 {
		t.Fatalf("withdrawals = %v, want two", waiting)
	}
	ids := func(w obj) (out []any) {
		for _, i := range list(w["items"]) {
			out = append(out, i["id"])
		}
		return out
	}
	at := slices.IndexFunc(waiting, func(w obj) bool { return w["user_id"] == driver.ID })
	if at < 0 {
		t.Fatalf("withdrawals = %v, want the driver's", waiting)
	}
	f.do(admin, "POST", "/v1/admin/withdrawals/"+driver.ID+"/send-back", obj{"transfer_ids": ids(waiting[at]), "note": "Please confirm your account"}, 200, "sending it back")
	f.told(driver, "withdrawal.sent_back")
	money(driver, payout, "ready")
	f.do(driver, "POST", "/v1/me/transfers/withdraw", nil, 200, "withdrawing again")
	for _, w := range waiting {
		f.do(admin, "POST", "/v1/admin/withdrawals/"+str(w["user_id"])+"/approve",
			obj{"transfer_ids": ids(w), "account_updated_at": w["account_updated_at"]}, 200, "approving a withdrawal")
	}
	f.told(driver, "withdrawal.sent")
	f.told(second, "withdrawal.sent")
	money(driver, payout, "sent")
	money(second, refund, "sent")

	var in, out int64
	if err := f.pool.QueryRow(t.Context(), `SELECT (SELECT SUM(amount_kobo) FROM payment_receipts)::bigint,
		(SELECT SUM(amount_kobo) FROM transfers WHERE status = 'sent')::bigint`).Scan(&in, &out); err != nil {
		t.Fatal(err)
	}
	if commission := fare*5/100 + fee*5/100; in != fare+price || in-out != commission {
		t.Fatalf("%d came in and %d went out, want %d in and a commission of %d", in, out, fare+price, commission)
	}
}

// ---------- the server ----------

type obj = map[string]any

type person struct{ ID, Email, Phone, access, renew string }

type flow struct {
	t       *testing.T
	base    string
	uploads string
	pool    *pgxpool.Pool
	log     *logBuffer
	people  int
}

// logBuffer collects the server's log, where the log mailer puts sign-in codes.
type logBuffer struct {
	mu sync.Mutex
	b  bytes.Buffer
}

func (l *logBuffer) Write(p []byte) (int, error) {
	l.mu.Lock()
	defer l.mu.Unlock()
	return l.b.Write(p)
}

func (l *logBuffer) String() string {
	l.mu.Lock()
	defer l.mu.Unlock()
	return l.b.String()
}

func startServer(t *testing.T) *flow {
	t.Helper()
	pool := dbtest.New(t) // skips without TEST_DATABASE_URL
	dbURL, err := url.Parse(os.Getenv("TEST_DATABASE_URL"))
	if err != nil {
		t.Fatal(err)
	}
	dbURL.Path = "/" + pool.Config().ConnConfig.Database
	maps := httptest.NewServer(http.HandlerFunc(fakeMaps))
	t.Cleanup(maps.Close)
	free, err := net.Listen("tcp", "127.0.0.1:0")
	if err != nil {
		t.Fatal(err)
	}
	addr := free.Addr().String()
	_ = free.Close()

	uploads := t.TempDir()
	for k, v := range map[string]string{
		"APP_ENV": "dev", "HTTP_ADDR": addr, "DATABASE_URL": dbURL.String(), "JWT_SECRET": "e2e", "DATA_KEY": "",
		"MAIL_DRIVER": "log", "PAYMENT_PROVIDER": "mock", "PAYSTACK_SECRET_KEY": "", "IDENTITY_PROVIDER": "manual",
		"UPLOAD_DIR": uploads, "UPLOAD_BUCKET": "", "FIREBASE_SERVICE_ACCOUNT_JSON": "", "SENTRY_DSN": "",
		"PAY_WINDOW": "30m", "COMMISSION_PCT": "5", "NO_SHOW_REFUND_PCT": "50", "MAX_KOBO_PER_KM": "15000", "LATE_CANCEL_REFUND": "24h:75,2h:50",
		"PLACES_PROVIDER": "photon", "GEOCODER_BASE_URL": maps.URL, "OVERPASS_URL": maps.URL + "/overpass",
		"ROUTING_PROVIDER": "osrm", "ROUTING_BASE_URL": maps.URL,
	} {
		t.Setenv(k, v)
	}
	f := &flow{t: t, base: "http://" + addr, uploads: uploads, pool: pool, log: &logBuffer{}}
	before := slog.Default()
	slog.SetDefault(slog.New(slog.NewJSONHandler(f.log, nil)))

	ctx, stop := context.WithCancel(context.Background())
	ended := make(chan error, 1)
	go func() { ended <- run(ctx) }()
	t.Cleanup(func() {
		stop()
		if err := <-ended; err != nil {
			t.Errorf("the server ended with %v", err)
		}
		slog.SetDefault(before)
		if t.Failed() {
			t.Logf("server log:\n%s", f.log)
		}
	})
	for deadline := time.Now().Add(20 * time.Second); ; time.Sleep(50 * time.Millisecond) {
		if resp, err := http.Get(f.base + "/healthz"); err == nil {
			_ = resp.Body.Close()
			return f
		}
		select {
		case err := <-ended:
			ended <- nil
			t.Fatalf("the server didn't start: %v", err)
		default:
		}
		if time.Now().After(deadline) {
			t.Fatal("the server didn't start in 20 seconds")
		}
	}
}

// do calls the API as who (nil: signed out) and checks the status code.
func (f *flow) do(who *person, method, path string, body any, want int, what string) obj {
	f.t.Helper()
	var r io.Reader
	kind := ""
	switch b := body.(type) {
	case nil:
	case form:
		r, kind = bytes.NewReader(b.body), b.kind
	default:
		j, err := json.Marshal(b)
		if err != nil {
			f.t.Fatal(err)
		}
		r, kind = bytes.NewReader(j), "application/json"
	}
	req, err := http.NewRequest(method, f.base+path, r)
	if err != nil {
		f.t.Fatal(err)
	}
	if kind != "" {
		req.Header.Set("Content-Type", kind)
	}
	if who != nil {
		req.Header.Set("Authorization", "Bearer "+who.access)
	}
	resp, err := http.DefaultClient.Do(req)
	if err != nil {
		f.t.Fatalf("%s: %v", what, err)
	}
	defer resp.Body.Close() //nolint:errcheck // read-only
	raw, _ := io.ReadAll(resp.Body)
	if resp.StatusCode != want {
		f.t.Fatalf("%s: HTTP %d %s, want %d", what, resp.StatusCode, raw, want)
	}
	out := obj{}
	if len(raw) > 0 {
		if err := json.Unmarshal(raw, &out); err != nil {
			f.t.Fatalf("%s: %v in %s", what, err, raw)
		}
	}
	return out
}

func (f *flow) exec(sql string, args ...any) {
	f.t.Helper()
	if _, err := f.pool.Exec(f.t.Context(), sql, args...); err != nil {
		f.t.Fatal(err)
	}
}

func (f *flow) signUp(name, phone string) *person {
	f.t.Helper()
	f.people++
	p := &person{Email: fmt.Sprintf("p%d@example.com", f.people), Phone: phone}
	f.do(nil, "POST", "/v1/auth/otp/request", obj{"email": p.Email}, 202, "asking for a code")
	m := regexp.MustCompile(`"to":"` + regexp.QuoteMeta(p.Email) + `".*?code is (\d{6})`).FindStringSubmatch(f.log.String())
	if m == nil {
		f.t.Fatalf("no code was sent to %s", p.Email)
	}
	wrong := "000000"
	if m[1] == wrong {
		wrong = "000001"
	}
	f.do(nil, "POST", "/v1/auth/otp/verify", obj{"email": p.Email, "code": wrong}, 401, "a wrong code")
	s := f.do(nil, "POST", "/v1/auth/otp/verify", obj{"email": p.Email, "code": m[1]}, 200, "the right code")
	p.ID, p.access, p.renew = str(s["user_id"]), str(s["access_token"]), str(s["refresh_token"])
	f.do(p, "PATCH", "/v1/me", obj{"full_name": name, "phone": phone}, 200, "adding a name and phone")
	return p
}

// refresh renews the session, as the app does after applying to drive.
func (f *flow) refresh(p *person) {
	f.t.Helper()
	s := f.do(nil, "POST", "/v1/auth/refresh", obj{"refresh_token": p.renew}, 200, "refreshing")
	p.access, p.renew = str(s["access_token"]), str(s["refresh_token"])
	if s["role"] != "driver" {
		f.t.Fatalf("role after applying = %v, want driver", s["role"])
	}
}

func (f *flow) accept(p *person, doc string) {
	f.t.Helper()
	d := f.do(nil, "GET", "/v1/legal/"+doc, nil, 200, "reading "+doc)
	f.do(p, "POST", "/v1/me/consents", obj{"document": doc, "version": d["version"]}, 201, "accepting "+doc)
}

// told waits for an event to reach someone's bell.
func (f *flow) told(p *person, event string) {
	f.t.Helper()
	var got []any
	for deadline := time.Now().Add(5 * time.Second); time.Now().Before(deadline); time.Sleep(50 * time.Millisecond) {
		got = nil
		for _, n := range list(f.do(p, "GET", "/v1/me/notifications", nil, 200, "notifications")["notifications"]) {
			got = append(got, n["type"])
		}
		if slices.Contains(got, any(event)) {
			return
		}
	}
	f.t.Fatalf("%s was never told %s, only %v", p.Email, event, got)
}

// shift moves a trip, and its bookings, to leave this long from now.
func (f *flow) shift(tripID string, in time.Duration) {
	f.t.Helper()
	leave := time.Now().Add(in)
	f.exec(`UPDATE bookings b SET board_at = board_at + ($2 - t.departure_at), alight_at = alight_at + ($2 - t.departure_at)
		FROM trips t WHERE t.id = b.trip_id AND t.id = $1`, tripID, leave)
	f.exec(`UPDATE trips SET departure_at = $2 WHERE id = $1`, tripID, leave)
}

// ---------- the live socket ----------

type socket struct {
	t      *testing.T
	conn   *websocket.Conn
	events chan string
}

func (f *flow) listen(p *person) *socket {
	f.t.Helper()
	conn, _, err := websocket.Dial(f.t.Context(), strings.Replace(f.base, "http", "ws", 1)+"/v1/ws",
		&websocket.DialOptions{HTTPHeader: http.Header{"Authorization": {"Bearer " + p.access}}})
	if err != nil {
		f.t.Fatalf("live socket: %v", err)
	}
	s := &socket{f.t, conn, make(chan string, 100)}
	f.t.Cleanup(func() { _ = conn.CloseNow() })
	go func() {
		defer close(s.events)
		for {
			var e struct {
				Type string `json:"type"`
			}
			if err := wsjson.Read(context.Background(), conn, &e); err != nil {
				return
			}
			s.events <- e.Type
		}
	}()
	return s
}

func (s *socket) say(v any) {
	s.t.Helper()
	if err := wsjson.Write(s.t.Context(), s.conn, v); err != nil {
		s.t.Fatal(err)
	}
}

// hears waits for an event, skipping others.
func (s *socket) hears(event string) {
	s.t.Helper()
	late := time.After(5 * time.Second)
	for {
		select {
		case e, open := <-s.events:
			if !open {
				s.t.Fatalf("the live socket closed before %s", event)
			}
			if e == event {
				return
			}
		case <-late:
			s.t.Fatalf("the app never heard %s", event)
		}
	}
}

// ---------- stand-ins and small helpers ----------

// Real places (lat, lng). Gwagwalada is on the road between the other two.
var (
	lokoja     = [2]float64{7.8023, 6.7430}
	gwagwalada = [2]float64{8.9428, 7.0819}
	abuja      = [2]float64{9.0474, 7.4349}
)

func place(name string, at [2]float64) obj {
	return obj{"name": name, "city": name, "lat": at[0], "lng": at[1]}
}

// fakeMaps answers as Photon (place search), Overpass and OSRM (routes).
func fakeMaps(w http.ResponseWriter, r *http.Request) {
	var out any
	switch {
	case strings.HasPrefix(r.URL.Path, "/route/"):
		var road [][2]float64 // lng, lat
		for _, leg := range [][2][2]float64{{lokoja, gwagwalada}, {gwagwalada, abuja}} {
			for i := range 50 {
				p := float64(i) / 49
				road = append(road, [2]float64{leg[0][1] + (leg[1][1]-leg[0][1])*p, leg[0][0] + (leg[1][0]-leg[0][0])*p})
			}
		}
		out = obj{"code": "Ok", "routes": []obj{{"distance": 200000, "duration": 9800, "geometry": obj{"coordinates": road}}}}
	case r.URL.Path == "/api":
		features := []obj{}
		for name, at := range map[string][2]float64{"Lokoja": lokoja, "Gwagwalada": gwagwalada, "Abuja": abuja} {
			if name == r.URL.Query().Get("q") {
				features = append(features, obj{"geometry": obj{"coordinates": []float64{at[1], at[0]}},
					"properties": obj{"name": name, "countrycode": "NG", "osm_key": "place", "osm_value": "city"}})
			}
		}
		out = obj{"features": features}
	default:
		out = obj{"elements": []obj{}}
	}
	_ = json.NewEncoder(w).Encode(out)
}

type form struct {
	kind string
	body []byte
}

// upload is a multipart form with a small PNG under every file name.
func upload(t *testing.T, files []string, fields map[string]string) form {
	t.Helper()
	var b bytes.Buffer
	w := multipart.NewWriter(&b)
	var errs []error
	for k, v := range fields {
		errs = append(errs, w.WriteField(k, v))
	}
	for _, name := range files {
		part, err := w.CreateFormFile(name, name+".png")
		if err != nil {
			t.Fatal(err)
		}
		_, err = part.Write([]byte("\x89PNG\r\n\x1a\n and the rest"))
		errs = append(errs, err)
	}
	if err := errors.Join(append(errs, w.Close())...); err != nil {
		t.Fatal(err)
	}
	return form{w.FormDataContentType(), b.Bytes()}
}

func num(v any) float64 { n, _ := v.(float64); return n }
func str(v any) string  { s, _ := v.(string); return s }

func list(v any) (out []obj) {
	items, _ := v.([]any)
	for _, i := range items {
		o, _ := i.(obj)
		out = append(out, o)
	}
	return out
}
