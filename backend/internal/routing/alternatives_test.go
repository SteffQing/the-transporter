package routing

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"math"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestGoogleRoutesReturnsAlternatives(t *testing.T) {
	first := encodePolyline([]Point{{7.8, 6.7}, {9.6, 6.5}}, 5)
	second := encodePolyline([]Point{{7.8, 6.7}, {8.2, 6.9}, {9.6, 6.5}}, 5)
	var body string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		raw, _ := io.ReadAll(r.Body)
		body = string(raw)
		_, _ = fmt.Fprintf(w, `{"routes":[{"distanceMeters":180000,"duration":"8500s","staticDuration":"7600s","polyline":{"encodedPolyline":%q}},{"distanceMeters":191000,"duration":"9000s","polyline":{"encodedPolyline":%q}}]}`, first, second)
	}))
	defer srv.Close()
	old := googleRoutesURL
	googleRoutesURL = srv.URL
	defer func() { googleRoutesURL = old }()

	routes, err := NewGoogleRoutes("test", srv.Client()).Routes(context.Background(), 7.8, 6.7, 9.6, 6.5)
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(body, `"computeAlternativeRoutes":true`) {
		t.Fatalf("request did not ask for alternatives: %s", body)
	}
	if len(routes) != 2 || routes[0].DistanceM != 180000 || routes[1].DistanceM != 191000 {
		t.Fatalf("routes = %+v", routes)
	}
	// Traffic adds 900 s to the first; the second had no traffic-free time, so no claim.
	if routes[0].TrafficDelayS == nil || *routes[0].TrafficDelayS != 900 || routes[1].TrafficDelayS != nil {
		t.Fatalf("traffic delays = %v, %v", routes[0].TrafficDelayS, routes[1].TrafficDelayS)
	}
}

func TestORSRoutesReturnsAlternatives(t *testing.T) {
	first := encodePolyline([]Point{{7.8, 6.7}, {9.6, 6.5}}, 5)
	second := encodePolyline([]Point{{7.8, 6.7}, {8.2, 6.9}, {9.6, 6.5}}, 5)
	var body string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		raw, _ := io.ReadAll(r.Body)
		body = string(raw)
		_, _ = fmt.Fprintf(w, `{"routes":[{"summary":{"distance":180000,"duration":8500},"geometry":%q},{"summary":{"distance":191000,"duration":9000},"geometry":%q}]}`, first, second)
	}))
	defer srv.Close()

	routes, err := (&ORS{BaseURL: srv.URL, APIKey: "test", Client: srv.Client()}).Routes(context.Background(), 7.80, 6.74, 7.78, 6.72) // Lokoja to Ganaja, short
	if err != nil {
		t.Fatal(err)
	}
	if !strings.Contains(body, `"target_count":2`) {
		t.Fatalf("request did not ask for two alternatives: %s", body)
	}
	if len(routes) != 2 || routes[0].DistanceM != 180000 || routes[1].DistanceM != 191000 {
		t.Fatalf("routes = %+v", routes)
	}
}

type alternativesFixture struct{ routes []Route }

func (f alternativesFixture) Route(_ context.Context, _, _, _, _ float64) (Route, error) {
	return f.routes[0], nil
}

func (f alternativesFixture) Routes(_ context.Context, _, _, _, _ float64) ([]Route, error) {
	return f.routes, nil
}

func TestServiceAlternativesAssignStableIDs(t *testing.T) {
	routes := []Route{
		{DistanceM: 180000, DurationS: 8500, Geometry: []Point{{7.8, 6.7}, {9.6, 6.5}}},
		{DistanceM: 191000, DurationS: 9000, Geometry: []Point{{7.8, 6.7}, {8.2, 6.9}, {9.6, 6.5}}},
	}
	got, err := NewService(alternativesFixture{routes: routes}, nil).Alternatives(context.Background(), 7.8, 6.7, 9.6, 6.5)
	if err != nil {
		t.Fatal(err)
	}
	if len(got) != 2 || got[0].ID == "" || got[1].ID == "" || got[0].ID == got[1].ID {
		t.Fatalf("alternative IDs are missing or not unique: %+v", got)
	}
	if got[0].ID != RouteID(routes[0]) || got[1].ID != RouteID(routes[1]) {
		t.Fatalf("IDs don't match route geometry: %+v", got)
	}
	if RouteID(routes[0]) != RouteID(routes[0]) {
		t.Fatal("same route geometry must have a stable ID")
	}
}

func TestRoutingServiceImplementsAlternativeRouter(t *testing.T) {
	routes := []Route{
		{DistanceM: 180000, DurationS: 8500, Geometry: []Point{{7.8, 6.7}, {9.6, 6.5}}},
		{DistanceM: 191000, DurationS: 9000, Geometry: []Point{{7.8, 6.7}, {8.2, 6.9}, {9.6, 6.5}}},
	}
	svc := NewService(alternativesFixture{routes: routes}, nil)
	var provider AlternativeRouter = svc
	got, err := provider.Routes(context.Background(), 7.8, 6.7, 9.6, 6.5)
	if err != nil {
		t.Fatal(err)
	}
	if len(got) != 2 || got[1].ID != RouteID(routes[1]) {
		t.Fatalf("routes = %+v", got)
	}
}

// line is n points along the given corners, so routes can be compared.
func line(n int, corners ...Point) []Point {
	var out []Point
	for c := 0; c+1 < len(corners); c++ {
		a, b := corners[c], corners[c+1]
		for i := 0; i < n; i++ {
			f := float64(i) / float64(n)
			out = append(out, Point{a.Lat + (b.Lat-a.Lat)*f, a.Lng + (b.Lng-a.Lng)*f})
		}
	}
	return append(out, corners[len(corners)-1])
}

// ORS plans alternatives only up to about 100 km. For Adavi to Minna the
// direct route comes first, then routes through a point either side of the
// middle; none of the requests asks ORS for its own alternatives.
func TestORSLongTripMakesItsOwnAlternatives(t *testing.T) {
	from, to := Point{7.60, 6.20}, Point{9.61, 6.55}
	var bodies []string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		raw, _ := io.ReadAll(r.Body)
		bodies = append(bodies, string(raw))
		var req struct{ Coordinates [][]float64 }
		_ = json.Unmarshal(raw, &req)
		corners := make([]Point, len(req.Coordinates))
		for i, c := range req.Coordinates {
			corners[i] = Point{c[1], c[0]}
		}
		dur := 12000 + 600*(len(corners)-2) // a via route is a little slower
		_, _ = fmt.Fprintf(w, `{"routes":[{"summary":{"distance":250000,"duration":%d},"geometry":%q}]}`, dur, encodePolyline(line(30, corners...), 5))
	}))
	defer srv.Close()

	routes, err := (&ORS{BaseURL: srv.URL, APIKey: "test", Client: srv.Client()}).Routes(context.Background(), from.Lat, from.Lng, to.Lat, to.Lng)
	if err != nil {
		t.Fatal(err)
	}
	for _, b := range bodies {
		if strings.Contains(b, "alternative_routes") {
			t.Fatalf("asked ORS for alternatives on a long trip: %s", b)
		}
	}
	if len(bodies) != 1+len(viaOffsets) {
		t.Fatalf("%d requests, want the direct one and %d via ones", len(bodies), len(viaOffsets))
	}
	if len(routes) != maxRouteChoices || routes[0].DurationS != 12000 {
		t.Fatalf("routes = %d (first %d s), want %d with the direct one first", len(routes), routes[0].DurationS, maxRouteChoices)
	}
	// The two kept via routes go either side of the direct line.
	mid := func(r Route) Point { return r.Geometry[len(r.Geometry)/2] }
	if (mid(routes[1]).Lng-mid(routes[0]).Lng)*(mid(routes[2]).Lng-mid(routes[0]).Lng) >= 0 {
		t.Fatalf("via routes should be on opposite sides: %+v %+v %+v", mid(routes[0]), mid(routes[1]), mid(routes[2]))
	}
}

func TestPickChoicesKeepsOnlyRealAlternatives(t *testing.T) {
	a, b := Point{7.6, 6.2}, Point{9.6, 6.55}
	direct := Route{DurationS: 10000, Geometry: line(30, a, b)}
	same := Route{DurationS: 10100, Geometry: line(30, a, Point{8.6, 6.38}, b)} // a few hundred metres off: the same road
	slow := Route{DurationS: 17000, Geometry: line(30, a, Point{8.6, 7.4}, b)}  // a big detour
	east := Route{DurationS: 11000, Geometry: line(30, a, Point{8.6, 7.0}, b)}  // by Zuba
	west := Route{DurationS: 11500, Geometry: line(30, a, Point{8.6, 5.8}, b)}  // the other side
	extra := Route{DurationS: 11200, Geometry: line(30, a, Point{8.6, 5.5}, b)} // one too many

	got := pickChoices(direct, func(yield func(Route) bool) {
		for _, c := range []Route{same, slow, east, west, extra} {
			if !yield(c) {
				return
			}
		}
	})
	if len(got) != 3 || got[1].DurationS != 11000 || got[2].DurationS != 11500 {
		t.Fatalf("kept %+v", got)
	}
}

func TestSidePointIsBesideTheMiddle(t *testing.T) {
	// Going north, left is west and right is east, a quarter of the way out.
	p := sidePoint(8, 6, 10, 6, 0.25)
	if math.Abs(p.Lat-9) > 1e-9 || p.Lng >= 6 {
		t.Fatalf("left of a trip north: %+v", p)
	}
	q := sidePoint(8, 6, 10, 6, -0.25)
	if q.Lng <= 6 || math.Abs(haversineM(9, 6, q.Lat, q.Lng)-0.25*haversineM(8, 6, 10, 6)) > 2000 {
		t.Fatalf("right of a trip north, a quarter of the length out: %+v", q)
	}
}

// When ORS's own estimate is over its limit, the alternatives request is
// refused; the long-trip choices are made instead of failing.
func TestORSRefusedAlternativesFallBackToOurOwn(t *testing.T) {
	var alternativesAsked, plain int
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		raw, _ := io.ReadAll(r.Body)
		if strings.Contains(string(raw), "alternative_routes") {
			alternativesAsked++
			w.WriteHeader(http.StatusBadRequest)
			_, _ = io.WriteString(w, `{"error":{"code":2004,"message":"Request parameters exceed the server configuration limits. The approximated route distance must not be greater than 100000.0 meters for use with the alternative Routes algorithm."}}`)
			return
		}
		plain++
		_, _ = fmt.Fprintf(w, `{"routes":[{"summary":{"distance":99000,"duration":5000},"geometry":%q}]}`, encodePolyline(line(10, Point{7.80, 6.74}, Point{8.3, 6.6}), 5))
	}))
	defer srv.Close()

	routes, err := (&ORS{BaseURL: srv.URL, APIKey: "test", Client: srv.Client()}).Routes(context.Background(), 7.80, 6.74, 8.3, 6.6)
	if err != nil {
		t.Fatal(err)
	}
	// The fake returns the same road every time, so only the direct one is kept.
	if alternativesAsked != 1 || plain != 1+len(viaOffsets) || len(routes) != 1 || routes[0].DistanceM != 99000 {
		t.Fatalf("alternatives asked %d, plain %d, routes %+v", alternativesAsked, plain, routes)
	}
}
