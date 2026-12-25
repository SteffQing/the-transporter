package admin_test

import (
	"context"
	"encoding/csv"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/admin"
	"github.com/steffqing/the-transporter/backend/internal/drivers"
	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
)

type logPage struct {
	Activity []admin.Activity
	Next     *string
}

// Every admin action from stages 1 and 2, done through the API, leaves exactly
// one entry with who, whom and why.
func TestEveryAdminActionIsLogged(t *testing.T) {
	s := newSite(t)
	sam := s.person("Sam Super", "super_admin")
	ngozi := s.person("Ngozi New", "rider")
	email := dbtest.One[string](t, s.pool, `SELECT email::text FROM users WHERE id = $1`, ngozi)

	soon := time.Now().Add(24 * time.Hour)
	tripID, dele := dbtest.Trip(t, s.pool, "published", soon)
	goes := dbtest.AddBooking(t, s.pool, tripID, "confirmed")
	dbtest.AddPayment(t, s.pool, goes, "paid")
	stays := dbtest.AddBooking(t, s.pool, tripID, "confirmed")
	dbtest.AddPayment(t, s.pool, stays, "paid")
	done, _ := dbtest.Trip(t, s.pool, "completed", time.Now().Add(-24*time.Hour))
	missed := dbtest.AddBooking(t, s.pool, done, "no_show")
	dbtest.AddPayment(t, s.pool, missed, "paid")
	s.exec(`UPDATE bookings SET no_show_fee_kobo = 50000 WHERE id = $1`, missed.ID)

	check := func(user, kind string) string {
		return dbtest.One[string](t, s.pool, `INSERT INTO checks (user_id, kind, details) VALUES ($1, $2, '{"nin": "12345678901"}') RETURNING id::text`, user, kind)
	}
	good, bad := check(dele, "licence"), check(dele, "vehicle")
	s.exec(`UPDATE drivers SET status = 'pending' WHERE user_id = $1`, dele)

	pat := goes.PassengerID
	s.bank(pat)
	ask := func(ref string) (body string) {
		s.exec(`INSERT INTO transfers (kind, user_id, booking_id, amount_kobo, reference, status, requested_at) VALUES ('refund', $1, $2, 700, $3, 'requested', now())`, pat, goes.ID, ref)
		return dbtest.One[string](t, s.pool, `SELECT json_build_object('transfer_ids', json_build_array(t.id), 'account_updated_at', b.updated_at)::text
			FROM transfers t JOIN bank_accounts b ON b.user_id = t.user_id WHERE t.reference = $1`, ref)
	}
	approve := ask("w1")
	back := strings.Split(ask("w2"), `, "account`)[0]
	s.exec(`INSERT INTO transfers (kind, user_id, trip_id, amount_kobo, reference, status, approved_at, attempts) VALUES ('payout', $1, $2, 900, 'w3', 'failed', now(), 8)`, dele, done)
	stuck := dbtest.One[string](t, s.pool, `SELECT id::text FROM transfers WHERE reference = 'w3'`)

	for _, a := range []struct {
		method, path, body, action, person, reason string
		kobo                                       int64
	}{
		{"POST", "/checks/" + good + "/approve", "", "check.approved", dele, "", 0},
		{"POST", "/checks/" + bad + "/reject", `{"note":"Blurry"}`, "check.rejected", dele, "Blurry", 0},
		{"POST", "/drivers/" + dele + "/approve", "", "driver.approved", dele, "", 0},
		{"POST", "/drivers/" + dele + "/suspend", `{"reason":"Fake papers"}`, "driver.suspended", dele, "Fake papers", 0},
		{"POST", "/drivers/" + dele + "/approve", "", "driver.unsuspended", dele, "", 0},
		{"POST", "/people/" + pat + "/block", `{"reason":"A fight"}`, "person.blocked", pat, "A fight", 0},
		{"POST", "/people/" + pat + "/unblock", "", "person.unblocked", pat, "", 0},
		{"POST", "/bookings/" + goes.ID + "/cancel", `{"reason":"Fell ill","refund_kobo":100000}`, "booking.cancelled", pat, "Fell ill", 100000},
		{"POST", "/trips/" + tripID + "/cancel", `{"reason":"Car trouble"}`, "trip.cancelled", dele, "Car trouble", 100000},
		{"POST", "/bookings/" + missed.ID + "/refund-no-show-fee", "", "no_show.refunded", missed.PassengerID, "", 50000},
		{"POST", "/withdrawals/" + pat + "/approve", approve, "withdrawal.approved", pat, "", 700},
		{"POST", "/withdrawals/" + pat + "/send-back", back + `, "note":"Not yet"}`, "withdrawal.sent_back", pat, "Not yet", 700},
		{"POST", "/transfers/" + stuck + "/retry", "", "withdrawal.retried", dele, "", 900},
		{"PUT", "/withdrawals/approval", `{"auto":true}`, "payouts.approval", "", "", 0},
		{"POST", "/admins", `{"email":"` + email + `","role":"admin"}`, "admin.added", ngozi, "", 0},
		{"PUT", "/admins/" + ngozi, `{"role":"super_admin"}`, "admin.changed", ngozi, "", 0},
		{"DELETE", "/admins/" + ngozi, "", "admin.removed", ngozi, "", 0},
		{"GET", "/money.csv?from=2026-12-01&to=2026-12-21", "", "money.downloaded", "", "", 0},
	} {
		before := dbtest.One[int](t, s.pool, `SELECT count(*)::int FROM activity`)
		w := s.as(sam, "super_admin", a.method, "/v1/admin"+a.path, a.body)
		if w.Code >= 300 {
			t.Fatalf("%s: HTTP %d %s", a.action, w.Code, w.Body)
		}
		if n := dbtest.One[int](t, s.pool, `SELECT count(*)::int FROM activity`); n != before+1 {
			t.Fatalf("%s left %d entries, want 1", a.action, n-before)
		}
		if ok := dbtest.One[bool](t, s.pool, `SELECT action = $1 AND admin_id::text = $2 AND COALESCE(person_id::text, '') = $3 AND reason = $4
			AND COALESCE(amount_kobo, 0) = $5 FROM activity ORDER BY id DESC LIMIT 1`, a.action, sam, a.person, a.reason, a.kobo); !ok {
			t.Errorf("%s: wrong entry %s", a.action, dbtest.One[string](t, s.pool, `SELECT row_to_json(a)::text FROM activity a ORDER BY id DESC LIMIT 1`))
		}
		// Refused the second time: nothing happened, so nothing is logged.
		if a.action != "money.downloaded" {
			if w := s.as(sam, "super_admin", a.method, "/v1/admin"+a.path, a.body); w.Code >= 300 {
				if n := dbtest.One[int](t, s.pool, `SELECT count(*)::int FROM activity`); n != before+1 {
					t.Errorf("%s: a refused action was logged", a.action)
				}
			}
		}
	}

	all := dbtest.One[string](t, s.pool, `SELECT string_agg(row_to_json(a)::text, ' ') FROM activity a`)
	if strings.Contains(all, "0123456789") || strings.Contains(all, "12345678901") {
		t.Fatal("an account number or a NIN is in the log")
	}

	page := read[logPage](t, s.as(sam, "super_admin", "GET", "/v1/admin/activity", ""))
	if len(page.Activity) != 18 || page.Next != nil || page.Activity[0].Action != "money.downloaded" || page.Activity[0].AdminName != "Sam Super" {
		t.Fatalf("log = %+v", page)
	}
	found := read[logPage](t, s.as(sam, "super_admin", "POST", "/v1/admin/activity", `{"q":"car trouble"}`))
	if len(found.Activity) != 1 || found.Activity[0].Route == nil || *found.Activity[0].Route != "Lokoja Main Market to Ganaja Junction" {
		t.Fatalf("search = %+v", found.Activity)
	}

	// A person's page shows what concerns them, also as a passenger of a trip.
	ada := s.person("Ada Admin", "admin")
	for id, want := range map[string]string{
		stays.PassengerID: "trip.cancelled",
		pat:               "withdrawal.sent_back withdrawal.approved booking.cancelled person.unblocked person.blocked",
		ngozi:             "admin.removed admin.changed admin.added",
	} {
		var got []string
		for _, a := range read[admin.Person](t, s.as(ada, "admin", "GET", "/v1/admin/people/"+id, "")).Activity {
			got = append(got, a.Action)
		}
		if strings.Join(got, " ") != want {
			t.Errorf("their page lists %v, want %s", got, want)
		}
	}
}

func TestNobodyCanChangeTheLog(t *testing.T) {
	s := newSite(t)
	ada, pat := s.person("Ada Admin", "admin"), s.person("Pat Passenger", "rider")
	block := func() *httptest.ResponseRecorder {
		return s.as(ada, "admin", "POST", "/v1/admin/people/"+pat+"/block", `{"reason":"A fight"}`)
	}
	s.want(block(), 200, "block")
	for _, sql := range []string{`UPDATE activity SET reason = ''`, `DELETE FROM activity`, `TRUNCATE activity`, `DELETE FROM users WHERE full_name = 'Pat Passenger'`} {
		if _, err := s.pool.Exec(context.Background(), sql); err == nil {
			t.Errorf("the database allowed %s", sql)
		}
	}
	if n := dbtest.One[int](t, s.pool, `SELECT count(*)::int FROM activity WHERE reason = 'A fight'`); n != 1 {
		t.Fatal("the entry is gone")
	}

	// If the log can't be written, the action doesn't happen either.
	s.want(s.as(ada, "admin", "POST", "/v1/admin/people/"+pat+"/unblock", ""), 200, "unblock")
	s.exec(`ALTER TABLE activity ADD CONSTRAINT broken CHECK (action <> 'person.blocked') NOT VALID`)
	s.want(block(), 500, "block without a log")
	if n := dbtest.One[int](t, s.pool, `SELECT count(*)::int FROM restrictions WHERE lifted_at IS NULL`); n != 0 {
		t.Fatal("they were blocked although it could not be logged")
	}
}

func TestLowRatings(t *testing.T) {
	s := newSite(t)
	ada := s.person("Ada Admin", "admin")
	rate := func(name string, stars ...int) string {
		tripID, driver := dbtest.Trip(t, s.pool, "completed", time.Now().Add(-24*time.Hour))
		s.exec(`UPDATE users SET full_name = $2 WHERE id = $1`, driver, name)
		for _, n := range stars {
			b := dbtest.AddBooking(t, s.pool, tripID, "completed")
			s.exec(`INSERT INTO ratings (booking_id, from_user, to_user, stars) VALUES ($1, $2, $3, $4)`, b.ID, b.PassengerID, driver, n)
		}
		return driver
	}
	rate("Bad", 3, 4, 4, 4, 4)
	worst := rate("Worst", 1, 2, 1, 2, 1, 2)
	rate("Exactly four", 4, 4, 4, 4, 4)
	four := rate("Only four of them", 1, 1, 1, 1)
	gone := rate("Gone", 1, 1, 1, 1, 1)
	s.exec(`UPDATE users SET deleted_at = now() WHERE id = $1`, gone)
	// A fifth bad rating, but as someone's passenger: it says nothing about their driving.
	other, otherDriver := dbtest.Trip(t, s.pool, "completed", time.Now().Add(-24*time.Hour))
	b := dbtest.AddBooking(t, s.pool, other, "completed")
	s.exec(`UPDATE bookings SET passenger_id = $2 WHERE id = $1`, b.ID, four)
	s.exec(`INSERT INTO ratings (booking_id, from_user, to_user, stars) VALUES ($1, $2, $3, 1)`, b.ID, otherDriver, four)

	low := read[struct{ Drivers []drivers.LowRated }](t, s.as(ada, "admin", "GET", "/v1/admin/drivers/low-rated", "")).Drivers
	if len(low) != 2 || low[0].UserID != worst || low[0].Rating != 1.5 || low[0].Ratings != 6 || low[1].FullName != "Bad" {
		t.Fatalf("low = %+v", low)
	}
}

func TestPeopleAndMoneyGoAllTheWayBack(t *testing.T) {
	s := newSite(t)
	ada := s.person("Ada Admin", "admin")
	s.exec(`INSERT INTO users (email, full_name, created_at) SELECT 'p' || n || '@example.com', 'Person ' || n, now() - (n / 50) * interval '1 day' FROM generate_series(1, 120) n`)
	s.exec(`INSERT INTO drivers (user_id, vehicle_make, vehicle_model, vehicle_color, plate_number, seats, created_at)
		SELECT id, 'Toyota', 'Corolla', 'Red', 'ABC ' || right(full_name, 2), 4, created_at FROM users WHERE role = 'rider' AND admin_role IS NULL`)
	s.exec(`INSERT INTO transfers (kind, user_id, amount_kobo, reference, status, created_at) SELECT 'refund', id, 500, 'r' || id, 'ready', created_at FROM users WHERE role = 'rider' AND admin_role IS NULL`)

	type page struct {
		Users, Movements []struct{ ID string }
		Drivers          []struct {
			UserID string `json:"user_id"`
		}
		Next *string
	}
	walk := func(path, key, value, q string) int {
		t.Helper()
		seen, after := map[string]bool{}, ""
		for range 10 {
			w := s.as(ada, "admin", "GET", "/v1/admin/"+path+"?"+key+"="+value+"&after="+after, "")
			if q != "" {
				w = s.as(ada, "admin", "POST", "/v1/admin/"+path, `{"q":"`+q+`","`+key+`":"`+value+`","after":"`+after+`"}`)
			}
			s.want(w, 200, path)
			p := read[page](t, w)
			for _, r := range append(p.Users, p.Movements...) {
				seen[r.ID] = true
			}
			for _, d := range p.Drivers {
				seen[d.UserID] = true
			}
			if p.Next == nil {
				return len(seen)
			}
			after = *p.Next
		}
		t.Fatalf("%s never ends", path)
		return 0
	}
	for _, c := range []struct {
		path, key, value, q string
		want                int
	}{
		{"users", "role", "rider", "", 120}, {"users", "role", "", "", 121}, {"users", "role", "rider", "Person 11", 11},
		{"drivers", "status", "", "", 120}, {"drivers", "status", "pending", "", 120}, {"drivers", "status", "approved", "", 0}, {"drivers", "status", "", "abc-99", 1},
		{"money", "x", "", "", 120}, {"money", "x", "", "p7@example", 1},
	} {
		if n := walk(c.path, c.key, c.value, c.q); n != c.want {
			t.Errorf("%s %s %q: %d rows, want %d", c.path, c.value, c.q, n, c.want)
		}
	}
	s.want(s.as(ada, "admin", "GET", "/v1/admin/users?after=nonsense", ""), 400, "a made-up page")
}

func TestMoneyDownload(t *testing.T) {
	s := newSite(t)
	sam, ada := s.person("Sam Super", "super_admin"), s.person("Ada Admin", "admin")
	evil := s.person(`=HYPERLINK("http://bad.example","Refund")`, "rider")
	plus := s.person(" +2 Ọlá, \"Junior\"", "rider")
	add := func(user, ref, at string, kobo int64) {
		s.exec(`INSERT INTO transfers (kind, user_id, amount_kobo, reference, status, sent_at) VALUES ('refund', $1, $4, $2, 'sent', $3::timestamptz)`, user, ref, at, kobo)
	}
	add(evil, "a", "2026-12-01T00:00:00+01:00", 123456) // the first moment of the first day in Lagos
	add(plus, "b", "2026-12-02T23:59:59+01:00", 5)      // the last of the last
	add(evil, "c", "2026-11-30T23:59:59+01:00", 1)
	add(evil, "d", "2026-12-03T00:00:00+01:00", 1)
	// A part payment the bank only reported as a total has no receipt to date it.
	tripID, _ := dbtest.Trip(t, s.pool, "published", time.Now().Add(24*time.Hour))
	b := dbtest.AddBooking(t, s.pool, tripID, "approved")
	id, _ := dbtest.AddPayment(t, s.pool, b, "awaiting")
	s.exec(`UPDATE payments SET received_kobo = 200, tsq_kobo = 200, created_at = '2026-12-02T10:00:00+01:00' WHERE id = $1`, id)

	const path = "/v1/admin/money.csv?from=2026-12-01&to=2026-12-02"
	s.want(s.as(ada, "super_admin", "GET", path, ""), http.StatusForbidden, "an admin")
	for _, q := range []string{"", "?from=2026-12-02&to=2026-12-01", "?from=yesterday&to=2026-12-01"} {
		s.want(s.as(sam, "super_admin", "GET", "/v1/admin/money.csv"+q, ""), 400, "dates "+q)
	}
	if n := dbtest.One[int](t, s.pool, `SELECT count(*)::int FROM activity`); n != 0 {
		t.Fatal("a refused download was logged")
	}

	w := s.as(sam, "super_admin", "GET", path, "")
	s.want(w, 200, "download")
	if ct := w.Header().Get("Content-Type"); !strings.HasPrefix(ct, "text/csv") {
		t.Fatalf("type %s", ct)
	}
	rows, err := csv.NewReader(strings.NewReader(strings.TrimPrefix(w.Body.String(), "\ufeff"))).ReadAll()
	if err != nil || len(rows) != 4 {
		t.Fatalf("%v in %s", err, w.Body)
	}
	if r := rows[1]; r[0] != "2026-12-01" || r[1] != "00:00" || r[2] != "Out" || r[4] != `'=HYPERLINK("http://bad.example","Refund")` || r[6] != "1234.56" {
		t.Errorf("first row %q", r)
	}
	if r := rows[2]; r[2] != "In" || r[3] != "Booking payment" || r[6] != "2.00" || r[7] != "Part paid" {
		t.Errorf("part payment %q", r)
	}
	if r := rows[3]; r[4] != "' +2 Ọlá, \"Junior\"" || r[6] != "0.05" || r[1] != "23:59" {
		t.Errorf("last row %q", r)
	}
	if d := dbtest.One[string](t, s.pool, `SELECT detail FROM activity WHERE action = 'money.downloaded' AND admin_id = $1`, sam); d != "2026-12-01 to 2026-12-02" {
		t.Fatalf("logged %q", d)
	}
}
