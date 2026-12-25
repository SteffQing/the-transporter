package admin_test

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/admin"
	"github.com/steffqing/the-transporter/backend/internal/auth"
	"github.com/steffqing/the-transporter/backend/internal/consent"
	"github.com/steffqing/the-transporter/backend/internal/drivers"
	"github.com/steffqing/the-transporter/backend/internal/money"
	"github.com/steffqing/the-transporter/backend/internal/payment"
	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
	"github.com/steffqing/the-transporter/backend/internal/platform/files"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/mail"
	"github.com/steffqing/the-transporter/backend/internal/platform/secret"
	"github.com/steffqing/the-transporter/backend/internal/pricing"
	"github.com/steffqing/the-transporter/backend/internal/trip"
	"github.com/steffqing/the-transporter/backend/internal/users"
	"github.com/steffqing/the-transporter/backend/internal/verification"
	"github.com/steffqing/the-transporter/backend/migrations"
)

type quiet struct{}

func (quiet) Send(string, string, any) {}

// site is the API wired as in main.go, with real tokens and real guards.
type site struct {
	t      *testing.T
	pool   *pgxpool.Pool
	mux    *http.ServeMux
	tokens *auth.Tokens
	auth   *auth.Service
	money  *money.Service
	gate   *verification.Gate
}

func newSite(t *testing.T) *site {
	t.Helper()
	pool := dbtest.New(t)
	box, err := secret.New("ZGV2LW9ubHktaW5zZWN1cmUtZGF0YS1rZXktMzJieSE=") // tests only
	if err != nil {
		t.Fatal(err)
	}
	tokens := auth.NewTokens("test-secret", 15*time.Minute)
	authSvc := auth.NewService(auth.Config{Secret: "test-secret", OTPTTL: time.Minute, MaxAttempts: 5, RefreshTTL: time.Hour}, pool, tokens, mail.LogSender{})
	rates := pricing.Rates{CommissionPct: 15, MaxKoboPerKm: 15000}
	moneySvc := money.NewService(pool, &payment.Mock{}, box)
	consents := consent.NewService(pool)
	gate := verification.NewGate(pool, consents)
	trips := trip.NewService(trip.Config{PayWindow: time.Hour, Rates: rates}, pool, moneySvc, quiet{}, gate, nil)
	moneySvc.SetBookings(trips)
	guards := httpx.Guards{
		User:       tokens.Require(),
		Driver:     tokens.Require("driver"),
		Admin:      authSvc.RequireAdmin(httpx.RoleAdmin, httpx.RoleSuperAdmin),
		SuperAdmin: authSvc.RequireAdmin(httpx.RoleSuperAdmin),
	}
	mux := http.NewServeMux()
	admin.NewHandler(pool, 15).Routes(mux, guards)
	money.NewHandler(moneySvc).Routes(mux, guards)
	trip.NewHandler(trips).Routes(mux, guards)
	checks := verification.NewService(verification.Config{Files: files.Dir(t.TempDir())}, pool, consents, box)
	verification.NewHandler(checks).Routes(mux, guards)
	drivers.NewHandler(drivers.NewStore(pool), checks).Routes(mux, guards)
	users.NewHandler(pool, files.Dir(t.TempDir()), checks).Routes(mux, guards)
	return &site{t, pool, mux, tokens, authSvc, moneySvc, gate}
}

func (s *site) exec(sql string, args ...any) {
	s.t.Helper()
	if _, err := s.pool.Exec(context.Background(), sql, args...); err != nil {
		s.t.Fatal(err)
	}
}

// person makes a user and returns their id. "admin" and "super_admin" are admin
// titles (admin_role) on top of the app role rider; "rider" and "driver" are the
// app role.
func (s *site) person(name, role string) string {
	s.t.Helper()
	id := dbtest.User(s.t, s.pool, name)
	if role == httpx.RoleAdmin || role == httpx.RoleSuperAdmin {
		s.exec(`UPDATE users SET admin_role = $2 WHERE id = $1`, id, role)
	} else {
		s.exec(`UPDATE users SET role = $2 WHERE id = $1`, id, role)
	}
	return id
}

// as calls the API with a token for id that says tokenRole.
func (s *site) as(id, tokenRole, method, path, body string) *httptest.ResponseRecorder {
	s.t.Helper()
	token, err := s.tokens.IssueAccess(id, tokenRole)
	if err != nil {
		s.t.Fatal(err)
	}
	r := httptest.NewRequest(method, path, strings.NewReader(body))
	r.Header.Set("Authorization", "Bearer "+token)
	w := httptest.NewRecorder()
	s.mux.ServeHTTP(w, r)
	return w
}

func (s *site) want(w *httptest.ResponseRecorder, code int, what string) {
	s.t.Helper()
	if w.Code != code {
		s.t.Fatalf("%s: HTTP %d %s, want %d", what, w.Code, w.Body, code)
	}
}

func read[T any](t *testing.T, w *httptest.ResponseRecorder) T {
	t.Helper()
	var v T
	if err := json.Unmarshal(w.Body.Bytes(), &v); err != nil {
		t.Fatalf("%v in %s", err, w.Body)
	}
	return v
}

const nobody = "00000000-0000-0000-0000-000000000000"

// The roles table in docs/admin-plan.md. Every admin endpoint is here.
func TestEachRoleReachesOnlyWhatTheTableAllows(t *testing.T) {
	s := newSite(t)
	people := map[string]string{
		"rider": s.person("Ria Rider", "rider"), "driver": s.person("Dan Driver", "driver"),
		"admin": s.person("Ada Admin", "admin"), "super_admin": s.person("Sam Super", "super_admin"),
	}
	const both, super = false, true
	for _, e := range []struct {
		method, path string
		superOnly    bool
	}{
		{"GET", "/v1/admin/overview", both},
		{"GET", "/v1/admin/users", both},
		{"GET", "/v1/admin/money", both},
		{"POST", "/v1/admin/money", both},
		{"GET", "/v1/admin/money.csv", super},
		{"GET", "/v1/admin/activity", super},
		{"POST", "/v1/admin/activity", super},
		{"POST", "/v1/admin/users", both},
		{"POST", "/v1/admin/drivers", both},
		{"GET", "/v1/admin/drivers/low-rated", both},
		{"POST", "/v1/admin/trips", both},
		{"POST", "/v1/admin/bookings/" + nobody + "/cancel", both},
		{"POST", "/v1/admin/search", both},
		{"GET", "/v1/admin/people/" + nobody, both},
		{"POST", "/v1/admin/people/" + nobody + "/block", both},
		{"POST", "/v1/admin/people/" + nobody + "/unblock", both},
		{"GET", "/v1/admin/drivers", both},
		{"POST", "/v1/admin/drivers/" + nobody + "/approve", both},
		{"POST", "/v1/admin/drivers/" + nobody + "/suspend", both},
		{"GET", "/v1/admin/checks", both},
		{"GET", "/v1/admin/checks/1/files/x.jpg", both},
		{"POST", "/v1/admin/checks/1/approve", both},
		{"POST", "/v1/admin/checks/1/reject", both},
		{"GET", "/v1/admin/trips", both},
		{"GET", "/v1/admin/trips/" + nobody + "/bookings", both},
		{"POST", "/v1/admin/trips/" + nobody + "/cancel", both},
		{"GET", "/v1/admin/routes", both},
		{"GET", "/v1/admin/withdrawals", both},
		{"PUT", "/v1/admin/withdrawals/approval", super},
		{"POST", "/v1/admin/withdrawals/" + nobody + "/approve", super},
		{"POST", "/v1/admin/withdrawals/" + nobody + "/send-back", super},
		{"POST", "/v1/admin/transfers/1/retry", super},
		{"POST", "/v1/admin/bookings/" + nobody + "/refund-no-show-fee", super},
		{"GET", "/v1/admin/admins", super},
		{"POST", "/v1/admin/admins", super},
		{"PUT", "/v1/admin/admins/" + nobody, super},
		{"DELETE", "/v1/admin/admins/" + nobody, super},
		{"GET", "/v1/admin/rules", both},
		{"POST", "/v1/admin/rules", super},
	} {
		for role, id := range people {
			allowed := role == "super_admin" || role == "admin" && !e.superOnly
			// The token claims the highest role: only the database counts.
			w := s.as(id, "super_admin", e.method, e.path, "")
			if refused := w.Code == http.StatusForbidden; refused == allowed || w.Code == http.StatusInternalServerError {
				t.Errorf("%s as %s: HTTP %d %s", e.method+" "+e.path, role, w.Code, w.Body)
			}
		}
		r := httptest.NewRequest(e.method, e.path, nil)
		w := httptest.NewRecorder()
		s.mux.ServeHTTP(w, r)
		s.want(w, http.StatusUnauthorized, e.path+" signed out")
	}
}

func (s *site) bank(user string) {
	s.t.Helper()
	s.exec(`INSERT INTO bank_accounts (user_id, bank_code, bank_name, account_number, last4, account_name) VALUES ($1, '058', 'GTBank', '0123456789', '6789', 'PAT')`, user)
}

func TestOnlySuperAdminsSeeAccountNumbersInFull(t *testing.T) {
	s := newSite(t)
	ada, sam := s.person("Ada Admin", "admin"), s.person("Sam Super", "super_admin")
	tripID, _ := dbtest.Trip(t, s.pool, "published", time.Now().Add(24*time.Hour))
	b := dbtest.AddBooking(t, s.pool, tripID, "cancelled")
	s.bank(b.PassengerID)
	s.exec(`INSERT INTO transfers (kind, user_id, booking_id, amount_kobo, reference, status, requested_at) VALUES ('refund', $1, $2, 100, 'r1', 'requested', now())`, b.PassengerID, b.ID)
	for _, path := range []string{"/v1/admin/withdrawals", "/v1/admin/people/" + b.PassengerID} {
		w := s.as(ada, "admin", "GET", path, "")
		s.want(w, http.StatusOK, path)
		if strings.Contains(w.Body.String(), "0123456789") || !strings.Contains(w.Body.String(), `"last4":"6789"`) {
			t.Errorf("an admin should see the last 4 digits only on %s: %s", path, w.Body)
		}
		// A token from before the migration says "admin"; the database says more.
		if w = s.as(sam, "admin", "GET", path, ""); !strings.Contains(w.Body.String(), "0123456789") {
			t.Errorf("a super admin should see the whole number on %s: %s", path, w.Body)
		}
	}
}

func TestManagingAdmins(t *testing.T) {
	s := newSite(t)
	sam := s.person("Sam Super", "super_admin")
	ngozi := s.person("Ngozi New", "rider")
	dele := s.person("Dele Driver", "driver")
	dbtest.Driver(t, s.pool, dele)
	email := func(id string) string {
		return dbtest.One[string](t, s.pool, `SELECT email::text FROM users WHERE id = $1`, id)
	}
	// title is the admin title ("" for none); appRole is users.role.
	title := func(id string) string {
		return dbtest.One[string](t, s.pool, `SELECT COALESCE(admin_role, '') FROM users WHERE id = $1`, id)
	}
	appRole := func(id string) string {
		return dbtest.One[string](t, s.pool, `SELECT role FROM users WHERE id = $1`, id)
	}
	call := func(who, method, path, body string) *httptest.ResponseRecorder {
		return s.as(who, "rider", method, "/v1/admin/admins"+path, body)
	}

	s.want(call(sam, "POST", "", `{"email":"stranger@example.com","role":"admin"}`), 404, "never signed in")
	s.want(call(sam, "POST", "", `{"email":"`+email(ngozi)+`","role":"driver"}`), 400, "not an admin role")
	s.want(call(sam, "POST", "", `{"email":" `+strings.ToUpper(email(ngozi))+` ","role":"admin"}`), 201, "add")
	s.want(call(sam, "POST", "", `{"email":"`+email(ngozi)+`","role":"admin"}`), 409, "add twice")
	if title(ngozi) != "admin" || appRole(ngozi) != "rider" {
		t.Fatalf("after adding: title %q, role %q", title(ngozi), appRole(ngozi))
	}

	// A driver can be an admin too: the app role is left alone.
	s.want(call(sam, "POST", "", `{"email":"`+email(dele)+`","role":"admin"}`), 201, "a driver's account")
	if title(dele) != "admin" || appRole(dele) != "driver" {
		t.Fatalf("a driver made admin: title %q, role %q", title(dele), appRole(dele))
	}
	s.want(call(sam, "DELETE", "/"+dele, ""), 204, "remove the driver as an admin")
	if title(dele) != "" || appRole(dele) != "driver" {
		t.Fatalf("a driver removed as admin: title %q, role %q", title(dele), appRole(dele))
	}

	// Sessions are not touched: the admin guards read the title from the database.
	session := func() {
		s.exec(`INSERT INTO refresh_tokens (user_id, token_hash, expires_at) VALUES ($1, gen_random_uuid()::text::bytea, now() + interval '1 day')`, ngozi)
	}
	live := func() int {
		return dbtest.One[int](t, s.pool, `SELECT count(*) FROM refresh_tokens WHERE user_id = $1 AND revoked_at IS NULL`, ngozi)
	}
	session()
	s.want(call(sam, "PUT", "/"+ngozi, `{"role":"super_admin"}`), 200, "promote")
	if title(ngozi) != "super_admin" || appRole(ngozi) != "rider" || live() != 1 {
		t.Fatalf("promoted: %q, role %q with %d sessions", title(ngozi), appRole(ngozi), live())
	}

	s.want(call(sam, "PUT", "/"+sam, `{"role":"admin"}`), 409, "own role")
	s.want(call(sam, "DELETE", "/"+sam, ""), 409, "remove yourself")

	s.exec(`INSERT INTO device_tokens (token, user_id, platform) VALUES ('browser', $1, 'web'), ('phone', $1, 'android')`, ngozi)
	s.want(call(sam, "DELETE", "/"+ngozi, ""), 204, "remove")
	if title(ngozi) != "" || appRole(ngozi) != "rider" || live() != 1 {
		t.Fatalf("removed: %q, role %q with %d sessions", title(ngozi), appRole(ngozi), live())
	}
	if left := dbtest.One[string](t, s.pool, `SELECT string_agg(token, ',') FROM device_tokens WHERE user_id = $1`, ngozi); left != "phone" {
		t.Fatalf("devices left: %s, want only the phone", left)
	}
	s.want(s.as(ngozi, "rider", "GET", "/v1/admin/overview", ""), 403, "their old session")
	s.want(call(sam, "DELETE", "/"+ngozi, ""), 404, "remove twice")

	list := read[struct{ Admins []admin.Admin }](t, call(sam, "GET", "", ""))
	if len(list.Admins) != 1 || list.Admins[0].ID != sam || list.Admins[0].Role != "super_admin" {
		t.Fatalf("admins = %+v", list.Admins)
	}
}

// Two super admins removing each other at once must leave one of them.
func TestThereIsAlwaysASuperAdmin(t *testing.T) {
	s := newSite(t)
	a, b := s.person("Ann", "super_admin"), s.person("Ben", "super_admin")
	done := make(chan int, 2)
	for _, p := range [][2]string{{a, b}, {b, a}} {
		go func() { done <- s.as(p[0], "super_admin", "DELETE", "/v1/admin/admins/"+p[1], "").Code }()
	}
	one, two := <-done, <-done
	if n := dbtest.One[int](t, s.pool, `SELECT count(*) FROM users WHERE admin_role = 'super_admin'`); n != 1 {
		t.Fatalf("%d super admins left (HTTP %d and %d)", n, one, two)
	}
}

func code(err error) string {
	var he *httpx.Error
	if errors.As(err, &he) {
		return he.Code
	}
	return ""
}

func TestABlockedPerson(t *testing.T) {
	s := newSite(t)
	ctx := context.Background()
	ada := s.person("Ada Admin", "admin")
	tripID, _ := dbtest.Trip(t, s.pool, "published", time.Now().Add(24*time.Hour))
	b := dbtest.AddBooking(t, s.pool, tripID, "confirmed")
	pat := b.PassengerID
	s.exec(`INSERT INTO consents (user_id, document, version) VALUES ($1, $2, $3)`, pat, consent.PrivacyNotice, consent.CurrentVersion(consent.PrivacyNotice))
	if err := s.gate.CanBook(ctx, pat); err != nil {
		t.Fatal(err)
	}

	path := "/v1/admin/people/" + pat
	s.want(s.as(ada, "admin", "POST", path+"/block", `{"reason":"  "}`), 400, "no reason")
	s.want(s.as(ada, "admin", "POST", path+"/block", `{"reason":"Fought with two drivers"}`), 200, "block")
	s.want(s.as(ada, "admin", "POST", path+"/block", `{"reason":"Again"}`), 409, "block twice")
	s.want(s.as(ada, "admin", "POST", "/v1/admin/people/"+ada+"/block", `{"reason":"x"}`), 409, "block an admin")

	for what, err := range map[string]error{"book": s.gate.CanBook(ctx, pat), "publish": s.gate.CanPublish(ctx, pat)} {
		if code(err) != "blocked" || !strings.Contains(err.Error(), "Contact support") {
			t.Errorf("%s: %v, want to be told to contact support", what, err)
		}
	}
	w := s.as(pat, "rider", "POST", "/v1/driver/apply", `{"vehicle_make":"Toyota","vehicle_model":"Corolla","vehicle_color":"Red","plate_number":"ABC 123 DE","seats":4}`)
	s.want(w, 403, "become a driver")
	if n := dbtest.One[int](t, s.pool, `SELECT count(*) FROM drivers WHERE user_id = $1`, pat); n != 0 {
		t.Fatal("became a driver while blocked")
	}

	// What they booked stays, and their money is still theirs.
	if st := dbtest.One[string](t, s.pool, `SELECT status FROM bookings WHERE id = $1`, b.ID); st != "confirmed" {
		t.Fatalf("booking is %s", st)
	}
	s.bank(pat)
	s.exec(`INSERT INTO transfers (kind, user_id, booking_id, amount_kobo, reference, status) VALUES ('refund', $1, $2, 500, 'r1', 'ready')`, pat, b.ID)
	s.want(s.as(pat, "rider", "POST", "/v1/me/transfers/withdraw", ""), 200, "withdraw while blocked")

	p := read[admin.Person](t, s.as(ada, "admin", "GET", path, ""))
	if !p.Blocked || len(p.Restrictions) != 1 || p.Restrictions[0].Reason != "Fought with two drivers" || *p.Restrictions[0].By != "Ada Admin" {
		t.Fatalf("blocked %v, %+v", p.Blocked, p.Restrictions)
	}
	if len(p.Bookings) != 1 || p.Bookings[0].Status != "confirmed" || p.Bookings[0].Route != "Lokoja Main Market to Ganaja Junction" {
		t.Fatalf("bookings = %+v", p.Bookings)
	}

	s.want(s.as(ada, "admin", "POST", path+"/unblock", ""), 200, "unblock")
	s.want(s.as(ada, "admin", "POST", path+"/unblock", ""), 409, "unblock twice")
	if err := s.gate.CanBook(ctx, pat); err != nil {
		t.Fatalf("after unblocking: %v", err)
	}
	p = read[admin.Person](t, s.as(ada, "admin", "GET", path, ""))
	if p.Blocked || len(p.Restrictions) != 1 || p.Restrictions[0].LiftedAt == nil {
		t.Fatalf("the old block should still be listed as lifted: %+v", p.Restrictions)
	}
}

func TestSuspendingADriverKeepsTheReason(t *testing.T) {
	s := newSite(t)
	ada := s.person("Ada Admin", "admin")
	tripID, dele := dbtest.Trip(t, s.pool, "published", time.Now().Add(24*time.Hour))
	path := "/v1/admin/drivers/" + dele
	s.want(s.as(ada, "admin", "POST", path+"/suspend", ""), 400, "no reason")
	s.want(s.as(ada, "admin", "POST", path+"/suspend", `{"reason":"Fake insurance"}`), 200, "suspend")
	s.want(s.as(ada, "admin", "POST", path+"/suspend", `{"reason":"Again"}`), 409, "suspend twice")
	p := read[admin.Person](t, s.as(ada, "admin", "GET", "/v1/admin/people/"+dele, ""))
	if p.Driver == nil || p.Driver.Status != "suspended" || len(p.Restrictions) != 1 || p.Restrictions[0].Reason != "Fake insurance" {
		t.Fatalf("driver %+v, %+v", p.Driver, p.Restrictions)
	}
	if len(p.Trips) != 1 || p.Trips[0].ID != tripID || p.Trips[0].Status != "published" {
		t.Fatalf("trips = %+v", p.Trips)
	}
	s.want(s.as(ada, "admin", "POST", path+"/approve", ""), 200, "lift it")
	if n := dbtest.One[int](t, s.pool, `SELECT count(*) FROM restrictions WHERE user_id = $1 AND lifted_at IS NOT NULL`, dele); n != 1 {
		t.Fatal("the suspension was not lifted")
	}
	s.want(s.as(ada, "admin", "POST", path+"/suspend", `{"reason":"Once more"}`), 200, "suspend again later")
}

func TestPersonPageAddsUp(t *testing.T) {
	s := newSite(t)
	ada := s.person("Ada Admin", "admin")
	tripID, dele := dbtest.Trip(t, s.pool, "completed", time.Now().Add(-5*time.Hour))
	b := dbtest.AddBooking(t, s.pool, tripID, "completed")
	dbtest.AddPayment(t, s.pool, b, "paid")
	s.exec(`INSERT INTO ratings (booking_id, from_user, to_user, stars, comment) VALUES ($1, $2, $3, 4, 'Careful driver'), ($1, $3, $2, 5, '')`, b.ID, b.PassengerID, dele)
	s.exec(`INSERT INTO transfers (kind, user_id, trip_id, amount_kobo, reference, status) VALUES ('payout', $1, $2, 85000, 'p1', 'ready')`, dele, tripID)
	s.exec(`INSERT INTO checks (user_id, kind, status, note) VALUES ($1, 'licence', 'rejected', 'Blurry'), ($1, 'nin', 'started', '')`, dele)

	d := read[admin.Person](t, s.as(ada, "admin", "GET", "/v1/admin/people/"+dele, ""))
	if d.Rating == nil || *d.Rating != 4 || d.RatingCount != 1 || d.Ratings[0].As != "driver" || d.Ratings[0].FromID != b.PassengerID {
		t.Fatalf("ratings = %+v", d.Ratings)
	}
	if d.OwedKobo != 85000 || d.SentKobo != 0 || len(d.Money) != 1 || d.Money[0].Kind != "payout" || d.Money[0].UserID != dele {
		t.Fatalf("owed %d, sent %d, %+v", d.OwedKobo, d.SentKobo, d.Money)
	}
	if len(d.Checks) != 1 || d.Checks[0].Note != "Blurry" || d.Trips[0].PaidKobo != 100000 || d.Trips[0].SeatsConfirmed != 1 {
		t.Fatalf("checks %+v, trips %+v", d.Checks, d.Trips)
	}
	p := read[admin.Person](t, s.as(ada, "admin", "GET", "/v1/admin/people/"+b.PassengerID, ""))
	if p.PaidInKobo != 100000 || len(p.Money) != 1 || p.Ratings[0].As != "passenger" || p.Bookings[0].DriverID != dele {
		t.Fatalf("passenger = %+v", p)
	}
	s.want(s.as(ada, "admin", "GET", "/v1/admin/people/not-an-id", ""), 404, "a bad link")

	s.exec(`UPDATE users SET deleted_at = now(), full_name = 'Deleted account', email = 'deleted-x@deleted.invalid' WHERE id = $1`, b.PassengerID)
	gone := read[admin.Person](t, s.as(ada, "admin", "GET", "/v1/admin/people/"+b.PassengerID, ""))
	if gone.DeletedAt == nil || gone.Email != "" || len(gone.Bookings)+len(gone.Money)+len(gone.Ratings) != 0 {
		t.Fatalf("a closed account still shows %+v", gone)
	}
}

func TestSearch(t *testing.T) {
	s := newSite(t)
	ada := s.person("Ada Admin", "admin")
	pat, dele := s.person("Pat O'Neil_Musa", "rider"), s.person("Dele Driver", "driver")
	dbtest.Driver(t, s.pool, dele) // plate KJA 482 XA
	s.exec(`UPDATE users SET phone = '+2348031234567', email = 'pat.musa@example.com' WHERE id = $1`, pat)
	gone := s.person("Pat Gone", "rider")
	s.exec(`UPDATE users SET deleted_at = now() WHERE id = $1`, gone)
	for q, want := range map[string]string{
		"o'neil": pat, "PAT.MUSA@": pat, "0803123": pat, "+234 803 123": pat, "2348031234567": pat, "803-1234": pat,
		"kja-482": dele, "482xa": dele, "KJA 482 XA": dele, "Neil_M": pat,
		"NeilxM": "", "0813": "", "%%%": "", "Gone": "",
	} {
		body, _ := json.Marshal(map[string]string{"q": q})
		w := s.as(ada, "admin", "POST", "/v1/admin/search", string(body))
		s.want(w, 200, q)
		found := read[struct{ People []admin.Found }](t, w).People
		if want == "" && len(found) > 0 || want != "" && (len(found) != 1 || found[0].ID != want) {
			t.Errorf("%q found %+v, want %q", q, found, want)
		}
	}
	s.want(s.as(ada, "admin", "POST", "/v1/admin/search", `{"q":" ab "}`), 400, "two letters")
}

// Migration 0033 moves the admin titles out of users.role. Someone who drives
// becomes a driver and keeps the title; everyone else becomes a rider.
func TestAdminTitlesMoveOutOfTheAppRole(t *testing.T) {
	s := newSite(t)
	run := func(name string) {
		t.Helper()
		sql, err := migrations.FS.ReadFile(name)
		if err != nil {
			t.Fatal(err)
		}
		s.exec(string(sql))
	}
	owner, helper, plain := s.person("Owner", "super_admin"), s.person("Helper", "admin"), s.person("Plain Driver", "driver")
	dbtest.Driver(t, s.pool, owner)
	both := func(id string) string {
		return dbtest.One[string](t, s.pool, `SELECT role || '/' || COALESCE(admin_role, '-') FROM users WHERE id = $1`, id)
	}
	run("0033_admin_role.down.sql")
	// Before 0033 there was one column, so the title was the role.
	oldRole := func(id string) string {
		return dbtest.One[string](t, s.pool, `SELECT role FROM users WHERE id = $1`, id)
	}
	if oldRole(owner) != "super_admin" || oldRole(helper) != "admin" || oldRole(plain) != "driver" {
		t.Fatalf("rolled back to %s, %s and %s", oldRole(owner), oldRole(helper), oldRole(plain))
	}
	run("0033_admin_role.up.sql")
	if got := both(owner); got != "driver/super_admin" {
		t.Fatalf("an admin who drives: %s", got)
	}
	if got := both(helper); got != "rider/admin" {
		t.Fatalf("an admin who does not drive: %s", got)
	}
	if got := both(plain); got != "driver/-" {
		t.Fatalf("a plain driver: %s", got)
	}
}
