package admin_test

import (
	"net/http"
	"strings"
	"testing"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
)

type routesBody struct {
	Days    int `json:"days"`
	Busiest []struct {
		From         string `json:"from"`
		To           string `json:"to"`
		Trips        int    `json:"trips"`
		Seats        int    `json:"seats"`
		PaidBookings int    `json:"paid_bookings"`
	} `json:"busiest"`
	Unmet []struct {
		From       string `json:"from"`
		To         string `json:"to"`
		Times      int    `json:"times"`
		LatestDate string `json:"latest_date"`
	} `json:"unmet"`
	Totals struct {
		Searches int `json:"searches"`
		NoRide   int `json:"no_ride"`
	} `json:"totals"`
}

func TestRoutesGroupsTripsAndSearches(t *testing.T) {
	s := newSite(t)
	ada := s.person("Ada Admin", "admin")
	dep := time.Now().Add(48 * time.Hour)

	// Lokoja Main Market to Ganaja Junction: two trips, one of them spelled differently, and one cancelled.
	a1, _ := dbtest.Trip(t, s.pool, "published", dep)
	a2, _ := dbtest.Trip(t, s.pool, "published", dep)
	s.exec(`UPDATE trip_stops SET name = '  LOKOJA MAIN MARKET ' WHERE trip_id = $1 AND seq = 0`, a2)
	gone, _ := dbtest.Trip(t, s.pool, "cancelled", dep)
	dbtest.AddBooking(t, s.pool, gone, "cancelled")
	paid := dbtest.AddBooking(t, s.pool, a1, "confirmed")
	dbtest.AddBooking(t, s.pool, a1, "completed")
	dbtest.AddBooking(t, s.pool, a2, "no_show")
	dbtest.AddBooking(t, s.pool, a2, "pending")
	dbtest.AddBooking(t, s.pool, a2, "cancelled")
	s.exec(`UPDATE bookings SET seats = 2 WHERE id = $1`, paid.ID)

	// Minna to Abuja: one trip, one paid booking of two seats.
	b, _ := dbtest.Trip(t, s.pool, "published", dep)
	s.exec(`UPDATE trip_stops SET name = CASE seq WHEN 0 THEN 'Minna' ELSE 'Abuja' END WHERE trip_id = $1`, b)
	s.exec(`UPDATE bookings SET seats = 2 WHERE id = $1`, dbtest.AddBooking(t, s.pool, b, "confirmed").ID)

	// Kano to Kaduna: published and booked 40 days ago, so only in the 90-day view.
	c, _ := dbtest.Trip(t, s.pool, "completed", dep.Add(-40*24*time.Hour))
	s.exec(`UPDATE trip_stops SET name = CASE seq WHEN 0 THEN 'Kano' ELSE 'Kaduna' END WHERE trip_id = $1`, c)
	old := dbtest.AddBooking(t, s.pool, c, "completed")
	s.exec(`UPDATE trips SET created_at = now() - interval '40 days' WHERE id = $1`, c)
	s.exec(`UPDATE bookings SET created_at = now() - interval '40 days' WHERE id = $1`, old.ID)

	// Searches: three with no ride (spelled alike), one by coordinates, two that found trips,
	// and an old one that only the longer views see.
	for _, name := range []string{"Lokoja", "lokoja ", " LOKOJA"} {
		s.exec(`INSERT INTO route_searches (from_name, to_name, travel_date, searched_on, results) VALUES ($1, 'Minna', '2031-01-05', (now() AT TIME ZONE 'Africa/Lagos')::date, 0)`, name)
	}
	s.exec(`INSERT INTO route_searches (from_name, to_name, from_lat, from_lng, to_lat, to_lng, travel_date, searched_on, results)
		VALUES ('', '', 8.99, 7.49, 9.07, 7.40, '2031-01-03', (now() AT TIME ZONE 'Africa/Lagos')::date - 2, 0)`)
	s.exec(`INSERT INTO route_searches (from_name, to_name, travel_date, searched_on, results) VALUES ('Lokoja', 'Abuja', '2031-01-05', (now() AT TIME ZONE 'Africa/Lagos')::date, 4), ('Lokoja', 'Abuja', '2031-01-05', (now() AT TIME ZONE 'Africa/Lagos')::date - 1, 1)`)
	s.exec(`INSERT INTO route_searches (from_name, to_name, travel_date, searched_on, results) VALUES ('Lokoja', 'Minna', '2031-02-01', (now() AT TIME ZONE 'Africa/Lagos')::date - 10, 0)`)

	get := func(days string) routesBody {
		t.Helper()
		w := s.as(ada, "admin", "GET", "/v1/admin/routes"+days, "")
		s.want(w, http.StatusOK, "routes"+days)
		return read[routesBody](t, w)
	}
	same := func(got, want string) bool { return strings.EqualFold(strings.TrimSpace(got), want) }

	r := get("?days=30")
	if r.Days != 30 || len(r.Busiest) != 2 {
		t.Fatalf("30 days: %+v", r)
	}
	if x := r.Busiest[0]; !same(x.From, "Lokoja Main Market") || !same(x.To, "Ganaja Junction") || x.Trips != 2 || x.Seats != 4 || x.PaidBookings != 3 {
		t.Errorf("busiest first: %+v", x)
	}
	if x := r.Busiest[1]; !same(x.From, "Minna") || !same(x.To, "Abuja") || x.Trips != 1 || x.Seats != 2 || x.PaidBookings != 1 {
		t.Errorf("busiest second: %+v", x)
	}
	if len(r.Unmet) != 2 {
		t.Fatalf("unmet: %+v", r.Unmet)
	}
	if x := r.Unmet[0]; !same(x.From, "Lokoja") || !same(x.To, "Minna") || x.Times != 4 || x.LatestDate != "2031-02-01" {
		t.Errorf("unmet first: %+v", x)
	}
	if x := r.Unmet[1]; x.From != "Near 8.99, 7.49" || x.To != "Near 9.07, 7.40" || x.Times != 1 || x.LatestDate != "2031-01-03" {
		t.Errorf("unmet by place: %+v", x)
	}
	if r.Totals.Searches != 7 || r.Totals.NoRide != 5 {
		t.Errorf("totals: %+v", r.Totals)
	}

	// The default is 30 days.
	if d := get(""); d.Days != 30 || len(d.Busiest) != 2 {
		t.Errorf("default: %+v", d)
	}

	r = get("?days=7")
	if r.Unmet[0].Times != 3 || r.Unmet[0].LatestDate != "2031-01-05" || r.Totals.Searches != 6 || r.Totals.NoRide != 4 {
		t.Errorf("7 days: %+v", r)
	}

	if r = get("?days=90"); len(r.Busiest) != 3 || !same(r.Busiest[2].From, "Kano") || r.Busiest[2].Trips != 1 || r.Busiest[2].Seats != 1 {
		t.Errorf("90 days: %+v", r.Busiest)
	}

	s.want(s.as(ada, "admin", "GET", "/v1/admin/routes?days=14", ""), http.StatusBadRequest, "days must be 7, 30 or 90")
	s.want(s.as(ada, "admin", "GET", "/v1/admin/routes?days=abc", ""), http.StatusBadRequest, "days not a number")
}

func TestRoutesAreForAdminsOnly(t *testing.T) {
	s := newSite(t)
	s.exec(`INSERT INTO route_searches (from_name, to_name, travel_date, searched_on, results) VALUES ('Lokoja', 'Minna', now()::date, now()::date, 0)`)
	for role, id := range map[string]string{"rider": s.person("Ria Rider", "rider"), "driver": s.person("Dan Driver", "driver")} {
		// Even a token that claims to be an admin's: the database decides.
		for _, claim := range []string{role, "super_admin"} {
			w := s.as(id, claim, "GET", "/v1/admin/routes", "")
			if w.Code != http.StatusForbidden {
				t.Errorf("%s with a %s token: HTTP %d %s", role, claim, w.Code, w.Body)
			}
			if strings.Contains(w.Body.String(), "Lokoja") {
				t.Errorf("%s was shown a search: %s", role, w.Body)
			}
		}
	}
	for _, role := range []string{"admin", "super_admin"} {
		s.want(s.as(s.person("Some "+role, role), role, "GET", "/v1/admin/routes", ""), http.StatusOK, role)
	}
}
