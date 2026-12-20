package trip

import (
	"math"
	"testing"
	"time"
)

func near(t *testing.T, got, want, tol float64, what string) {
	t.Helper()
	if math.Abs(got-want) > tol {
		t.Fatalf("%s = %.1f, want %.1f (±%.0f)", what, got, want, tol)
	}
}

func TestNewTripRouteStitchesLegs(t *testing.T) {
	// An L-shaped route: 11 km east, then 133 km north.
	r, err := newTripRoute([]routeLeg{
		{pts: []LatLng{{7.80, 6.00}, {7.80, 6.10}}, distanceM: 11000},
		{pts: []LatLng{{7.80, 6.10}, {9.00, 6.10}}, distanceM: 133400},
	})
	if err != nil {
		t.Fatal(err)
	}
	near(t, r.total, 144400, 0.5, "total")
	if len(r.pts) != 3 {
		t.Fatalf("joint point should appear once, got %d points", len(r.pts))
	}

	along, off := r.project(7.80, 6.05)
	near(t, along, 5500, 30, "halfway along the first leg")
	near(t, off, 0, 30, "off-route distance on the road")

	along, off = r.project(8.40, 6.10)
	near(t, along, 11000+0.5*133400, 200, "halfway along the second leg")
	near(t, off, 0, 30, "off-route distance on the second leg")

	along, off = r.project(7.82, 6.03)
	near(t, along, 3300, 30, "along for a point beside the road")
	near(t, off, haversineM(7.82, 6.03, 7.80, 6.03), 50, "distance off the road")

	at := r.pointAt(5500)
	near(t, at.Lat, 7.80, 0.0005, "lat at 5.5 km")
	near(t, at.Lng, 6.05, 0.001, "lng at 5.5 km")
	if p := r.pointAt(-100); p != r.pts[0] {
		t.Fatalf("point before the start = %+v, want the first point", p)
	}
	if p := r.pointAt(1e9); p != r.pts[len(r.pts)-1] {
		t.Fatalf("point past the end = %+v, want the last point", p)
	}
}

func TestNewTripRouteRejectsEmptyLegs(t *testing.T) {
	if _, err := newTripRoute([]routeLeg{{pts: []LatLng{{7.8, 6.7}}, distanceM: 1000}}); err == nil {
		t.Fatal("one-point leg should fail")
	}
	if _, err := newTripRoute([]routeLeg{{pts: []LatLng{{7.8, 6.7}, {7.8, 6.7}}, distanceM: 1000}}); err == nil {
		t.Fatal("zero-length leg should fail")
	}
	if _, err := newTripRoute(nil); err == nil {
		t.Fatal("no legs should fail")
	}
}

func TestRouteGeoJSONRoundTrip(t *testing.T) {
	r, err := newTripRoute([]routeLeg{{pts: []LatLng{{7.80, 6.00}, {7.90, 6.05}, {8.00, 6.10}}, distanceM: 26000}})
	if err != nil {
		t.Fatal(err)
	}
	geo, err := r.geoJSON()
	if err != nil {
		t.Fatal(err)
	}
	back, err := parseRouteGeoJSON(geo, int(math.Round(r.total)))
	if err != nil {
		t.Fatal(err)
	}
	near(t, back.total, 26000, 0.5, "round-tripped total")
	along, off := back.project(7.90, 6.05)
	wantAlong, _ := r.project(7.90, 6.05)
	near(t, along, wantAlong, 1, "round-tripped projection")
	near(t, off, 0, 30, "round-tripped off-route distance")
	if _, err := parseRouteGeoJSON("", 1000); err == nil {
		t.Fatal("empty geometry should fail")
	}
	if _, err := parseRouteGeoJSON(geo, 0); err == nil {
		t.Fatal("zero total should fail")
	}
}

func TestInterpolateMinutes(t *testing.T) {
	stops := []Stop{
		{Seq: 0, DistanceFromStart: 0, MinutesAfterStart: 0},
		{Seq: 1, DistanceFromStart: 1000, MinutesAfterStart: 10},
		{Seq: 2, DistanceFromStart: 3000, MinutesAfterStart: 40},
	}
	cases := []struct {
		at   float64
		want int
	}{
		{-50, 0}, {0, 0}, {500, 5}, {1000, 10}, {1500, 18}, {2000, 25}, {3000, 40}, {9000, 40},
	}
	for _, c := range cases {
		if got := interpolateMinutes(stops, c.at); got != c.want {
			t.Errorf("minutes at %.0f m = %d, want %d", c.at, got, c.want)
		}
	}
	// Two stops (origin and destination) spread the drive time over the route.
	two := []Stop{{Seq: 0, DistanceFromStart: 0, MinutesAfterStart: 0}, {Seq: 1, DistanceFromStart: 200000, MinutesAfterStart: 240}}
	if got := interpolateMinutes(two, 100000); got != 120 {
		t.Errorf("halfway minutes = %d, want 120", got)
	}
	if got := interpolateMinutes(two, 50000); got != 60 {
		t.Errorf("quarter-way minutes = %d, want 60", got)
	}
}

func TestStopDistancesPlacesStopsOnTheRoute(t *testing.T) {
	r, err := newTripRoute([]routeLeg{
		{pts: []LatLng{{7.80, 6.00}, {7.80, 6.10}}, distanceM: 11000},
		{pts: []LatLng{{7.80, 6.10}, {9.00, 6.10}}, distanceM: 133400},
	})
	if err != nil {
		t.Fatal(err)
	}
	stops := []Stop{
		{Seq: 0, Lat: 7.80, Lng: 6.00},
		{Seq: 1, Lat: 7.80, Lng: 6.10},
		{Seq: 2, Lat: 9.00, Lng: 6.10},
	}
	got := stopDistances(r, stops)
	if got[0] != 0 || got[1] != 11000 || got[2] != 144400 {
		t.Fatalf("stop distances = %v, want [0 11000 144400]", got)
	}
}

// dueNorth builds a straight trip from lat from to lat to along one longitude,
// departing 2 hours from now with one stop at each end.
func dueNorth(from, to float64) Trip {
	total := int(math.Round(haversineM(from, 6.0, to, 6.0)))
	r, _ := newTripRoute([]routeLeg{{pts: []LatLng{{from, 6.0}, {to, 6.0}}, distanceM: total}})
	dep := time.Now().Add(2 * time.Hour)
	return Trip{
		ID: "trip-1", Status: Published, DepartureAt: dep, SeatsTotal: 3,
		ContributionKobo: 800000, TotalDistanceM: total, route: r,
		Stops: []Stop{
			{Seq: 0, Name: "Kabba", City: "Kabba", Lat: from, Lng: 6.0, At: dep, DistanceFromStart: 0},
			{Seq: 1, Name: "Minna", City: "Minna", Lat: to, Lng: 6.0, MinutesAfterStart: 240, At: dep.Add(240 * time.Minute), DistanceFromStart: total},
		},
	}
}

func TestMatchTripBoardsAlongTheRoute(t *testing.T) {
	trip := dueNorth(7.80, 9.60)
	now := time.Now()
	lat1, lng1 := 7.90, 6.0 // on the route, 11 km in
	lat2, lng2 := 9.00, 6.0 // on the route, 133 km in
	m, ok := matchTrip(&trip, SearchQuery{FromCity: "Zariagi", FromLat: &lat1, FromLng: &lng1,
		ToCity: "Lapai", ToLat: &lat2, ToLng: &lng2, SearchRadiusKm: 25}, now)
	if !ok {
		t.Fatal("trip along the route should match")
	}
	if m.board.Name != "Zariagi" || m.alight.Name != "Lapai" {
		t.Fatalf("names = %q, %q; want the picked places", m.board.Name, m.alight.Name)
	}
	near(t, float64(m.board.DistanceFromStart), haversineM(7.80, 6.0, 7.90, 6.0), 100, "board position")
	near(t, float64(m.alight.DistanceFromStart), haversineM(7.80, 6.0, 9.00, 6.0), 100, "alight position")
	near(t, m.board.Lat, 7.90, 0.002, "board lat")
	near(t, m.alight.Lat, 9.00, 0.002, "alight lat")
	wantMinutes := int(math.Round(240 * haversineM(7.80, 6.0, 7.90, 6.0) / float64(trip.TotalDistanceM)))
	if diff := m.board.MinutesAfterStart - wantMinutes; diff < -1 || diff > 1 {
		t.Fatalf("board minutes = %d, want about %d", m.board.MinutesAfterStart, wantMinutes)
	}
	if !m.board.At.After(now) || !m.alight.At.After(m.board.At) {
		t.Fatalf("times out of order: board %v, alight %v", m.board.At, m.alight.At)
	}
}

func TestMatchTripRespectsRadiiAndDirection(t *testing.T) {
	trip := dueNorth(7.80, 9.60)
	now := time.Now()
	on := 7.90
	side := 6.30 // about 33 km east of the route at this latitude
	cases := []struct {
		name                   string
		fromL, fromG, toL, toG float64
		radius                 int
		want                   bool
	}{
		{"both on the route", 7.90, 6.0, 9.00, 6.0, 25, true},
		{"destination 33 km off the route", 7.90, 6.0, 9.00, side, 25, false},
		{"pickup 33 km off with the default 25 km radius", 7.90, side, 9.00, 6.0, 25, false},
		{"pickup 33 km off with a 50 km radius", 7.90, side, 9.00, 6.0, 50, true},
		{"destination before pickup", 9.00, 6.0, 7.90, 6.0, 25, false},
	}
	for _, c := range cases {
		lat1, lng1, lat2, lng2 := c.fromL, c.fromG, c.toL, c.toG
		_, ok := matchTrip(&trip, SearchQuery{FromLat: &lat1, FromLng: &lng1, ToLat: &lat2, ToLng: &lng2, SearchRadiusKm: c.radius}, now)
		if ok != c.want {
			t.Errorf("%s: matched = %v, want %v", c.name, ok, c.want)
		}
	}
	_ = on

	// Once the car has left the pickup point, it no longer matches.
	left := dueNorth(7.80, 9.60)
	left.DepartureAt = now.Add(-5 * time.Hour)
	first, second := 7.90, 9.00
	lng := 6.0
	if _, ok := matchTrip(&left, SearchQuery{FromLat: &first, FromLng: &lng, ToLat: &second, ToLng: &lng, SearchRadiusKm: 25}, now); ok {
		t.Error("a trip that has already left the pickup point should not match")
	}
}

func TestMatchTripWithoutCoordinatesUsesStops(t *testing.T) {
	trip := dueNorth(7.80, 9.60)
	now := time.Now()
	m, ok := matchTrip(&trip, SearchQuery{FromCity: "kabba", ToCity: "MINNA", SearchRadiusKm: 25}, now)
	if !ok {
		t.Fatal("city search should match the stops")
	}
	if m.board.Name != "Kabba" || m.alight.Name != "Minna" || m.alight.DistanceFromStart != trip.TotalDistanceM {
		t.Fatalf("got %+v → %+v", m.board, m.alight)
	}
	if _, ok := matchTrip(&trip, SearchQuery{FromCity: "Kabba", ToCity: "Lapai", SearchRadiusKm: 25}, now); ok {
		t.Fatal("a city that is not a stop should not match without coordinates")
	}
}

func TestLegacyTripWithoutRouteMatchesStops(t *testing.T) {
	// A trip published before routes were stored: match its stops by city or
	// by being within the pickup radius.
	dep := time.Now().Add(2 * time.Hour)
	trip := Trip{
		ID: "old", Status: Published, DepartureAt: dep, SeatsTotal: 3, TotalDistanceM: 10000,
		Stops: []Stop{
			{Seq: 0, Name: "Lokoja Main Market", City: "Lokoja", Lat: 7.8023, Lng: 6.7429, At: dep, DistanceFromStart: 0},
			{Seq: 1, Name: "Ganaja Junction", City: "Lokoja", Lat: 7.7820, Lng: 6.7230, MinutesAfterStart: 60, At: dep.Add(time.Hour), DistanceFromStart: 10000},
		},
	}
	lat, lng := 7.8123, 6.6393 // Zariagi, within 25 km of the first stop
	toLat, toLng := 7.7820, 6.7230
	m, ok := matchTrip(&trip, SearchQuery{FromLat: &lat, FromLng: &lng, ToCity: "Lokoja", ToLat: &toLat, ToLng: &toLng, SearchRadiusKm: 25}, time.Now())
	if !ok || m.board.DistanceFromStart != 0 || m.alight.DistanceFromStart != 10000 {
		t.Fatalf("legacy match = %+v, %v", m, ok)
	}
}
