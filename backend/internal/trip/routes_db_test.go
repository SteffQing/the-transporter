package trip

import (
	"context"
	"strings"
	"testing"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
)

func lagosToday(t *testing.T, s *Service) string {
	t.Helper()
	return dbtest.One[string](t, s.pool, `SELECT to_char((now() AT TIME ZONE 'Africa/Lagos')::date, 'YYYY-MM-DD')`)
}

func TestASearchIsKeptAsPlacesAndDaysOnly(t *testing.T) {
	s, pool, _ := setupWith(t, bendRouter{})
	ctx := context.Background()
	dep := time.Now().Add(3 * time.Hour)
	dbtest.Trip(t, pool, "published", dep)
	date := dep.In(lagos).Format(time.DateOnly)

	// A search that finds the trip.
	found, err := s.Search(ctx, SearchQuery{FromCity: "  Lokoja ", ToCity: "Lokoja", Date: date, Seats: 3, SearchRadiusKm: 25,
		FromLat: ptr(7.80234), FromLng: ptr(6.74291), ToLat: ptr(7.7820), ToLng: ptr(6.7230)})
	if err != nil || len(found) != 1 {
		t.Fatalf("search: %d results, %v", len(found), err)
	}
	// One that finds nothing, by name only.
	if none, err := s.Search(ctx, SearchQuery{FromCity: "Lokoja", ToCity: "Minna", Date: "2031-01-02"}); err != nil || len(none) != 0 {
		t.Fatalf("empty search: %d results, %v", len(none), err)
	}
	// Searches that fail are not kept.
	for _, bad := range []SearchQuery{
		{FromCity: "Lokoja", ToCity: "Minna", Date: "not a date"},
		{FromCity: "Lokoja", Date: date},
		{FromCity: "Lokoja", ToCity: "Minna", Date: date, SearchRadiusKm: 500},
	} {
		if _, err := s.Search(ctx, bad); err == nil {
			t.Fatalf("%+v should have been refused", bad)
		}
	}
	if n := dbtest.One[int](t, pool, `SELECT count(*) FROM route_searches`); n != 2 {
		t.Fatalf("%d searches kept, want 2", n)
	}

	row := func(results int) (from, to string, lat, lng float64, travel, on string) {
		t.Helper()
		err := pool.QueryRow(ctx, `SELECT from_name, to_name, COALESCE(from_lat, 0)::float8, COALESCE(from_lng, 0)::float8,
				to_char(travel_date, 'YYYY-MM-DD'), to_char(searched_on, 'YYYY-MM-DD')
			FROM route_searches WHERE results = $1`, results).Scan(&from, &to, &lat, &lng, &travel, &on)
		if err != nil {
			t.Fatal(err)
		}
		return
	}
	from, to, lat, lng, travel, on := row(1)
	if from != "Lokoja" || to != "Lokoja" || lat != 7.80 || lng != 6.74 || travel != date || on != lagosToday(t, s) {
		t.Fatalf("kept %q %q %v %v travel %s on %s", from, to, lat, lng, travel, on)
	}
	from, to, lat, lng, travel, _ = row(0)
	if from != "Lokoja" || to != "Minna" || lat != 0 || lng != 0 || travel != "2031-01-02" {
		t.Fatalf("kept %q %q %v %v travel %s", from, to, lat, lng, travel)
	}

	// Nothing in the table can say who searched, how many seats or from where.
	cols := dbtest.One[string](t, pool, `SELECT string_agg(column_name, ',' ORDER BY column_name) FROM information_schema.columns WHERE table_name = 'route_searches'`)
	if want := "from_lat,from_lng,from_name,id,results,searched_on,to_lat,to_lng,to_name,travel_date"; cols != want {
		t.Fatalf("columns %s, want %s", cols, want)
	}
}

func TestSearchesOlderThan90DaysAreDeleted(t *testing.T) {
	s, pool, _ := setupWith(t, nil)
	for _, age := range []int{0, 89, 90, 91, 400} {
		exec(t, pool, `INSERT INTO route_searches (from_name, to_name, travel_date, searched_on, results)
			VALUES ('Lokoja', 'Minna', now()::date, (now() AT TIME ZONE 'Africa/Lagos')::date - $1::int, 0)`, age)
	}
	n, err := s.PruneSearches(context.Background())
	if err != nil || n != 2 {
		t.Fatalf("deleted %d rows, %v; want 2", n, err)
	}
	ages := dbtest.One[string](t, pool, `SELECT string_agg(((now() AT TIME ZONE 'Africa/Lagos')::date - searched_on)::text, ',' ORDER BY searched_on DESC) FROM route_searches`)
	if ages != "0,89,90" {
		t.Fatalf("rows left aged %s days, want 0,89,90", ages)
	}
}

func TestARecordingProblemNeverFailsASearch(t *testing.T) {
	s, pool, _ := setupWith(t, bendRouter{})
	exec(t, pool, `DROP TABLE route_searches`)
	dep := time.Now().Add(3 * time.Hour)
	dbtest.Trip(t, pool, "published", dep)
	res, err := s.Search(context.Background(), SearchQuery{FromCity: "Lokoja", ToCity: "Lokoja", Date: dep.In(lagos).Format(time.DateOnly),
		FromLat: ptr(7.8023), FromLng: ptr(6.7429), ToLat: ptr(7.7820), ToLng: ptr(6.7230)})
	if err != nil || len(res) != 1 {
		t.Fatalf("search with nowhere to record: %d results, %v", len(res), err)
	}
}

func TestLongPlaceNamesAreCut(t *testing.T) {
	if got := clip(strings.Repeat("é", 300)); len([]rune(got)) != maxPlaceName {
		t.Fatalf("kept %d characters", len([]rune(got)))
	}
}
