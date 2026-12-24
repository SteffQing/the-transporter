package routing

import (
	"context"
	"fmt"
	"io"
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
		_, _ = fmt.Fprintf(w, `{"routes":[{"distanceMeters":180000,"duration":"8500s","polyline":{"encodedPolyline":%q}},{"distanceMeters":191000,"duration":"9000s","polyline":{"encodedPolyline":%q}}]}`, first, second)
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

// ORS plans alternatives only up to about 100 km: Lokoja to Minna gets the
// one route, without asking for alternatives.
func TestORSLongTripAsksForOneRoute(t *testing.T) {
	line := encodePolyline([]Point{{7.8, 6.7}, {9.6, 6.5}}, 5)
	var bodies []string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		raw, _ := io.ReadAll(r.Body)
		bodies = append(bodies, string(raw))
		_, _ = fmt.Fprintf(w, `{"routes":[{"summary":{"distance":250000,"duration":12000},"geometry":%q}]}`, line)
	}))
	defer srv.Close()

	routes, err := (&ORS{BaseURL: srv.URL, APIKey: "test", Client: srv.Client()}).Routes(context.Background(), 7.8, 6.7, 9.6, 6.5)
	if err != nil {
		t.Fatal(err)
	}
	if len(bodies) != 1 || strings.Contains(bodies[0], "alternative_routes") {
		t.Fatalf("requests = %q, want one without alternatives", bodies)
	}
	if len(routes) != 1 || routes[0].DistanceM != 250000 {
		t.Fatalf("routes = %+v", routes)
	}
}

// When ORS's own estimate is over its limit, the alternatives request is
// refused; the one route is asked for instead of failing.
func TestORSRefusedAlternativesFallBackToOneRoute(t *testing.T) {
	line := encodePolyline([]Point{{7.80, 6.74}, {8.3, 6.6}}, 5)
	var calls int
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		raw, _ := io.ReadAll(r.Body)
		calls++
		if strings.Contains(string(raw), "alternative_routes") {
			w.WriteHeader(http.StatusBadRequest)
			_, _ = io.WriteString(w, `{"error":{"code":2004,"message":"Request parameters exceed the server configuration limits. The approximated route distance must not be greater than 100000.0 meters for use with the alternative Routes algorithm."}}`)
			return
		}
		_, _ = fmt.Fprintf(w, `{"routes":[{"summary":{"distance":99000,"duration":5000},"geometry":%q}]}`, line)
	}))
	defer srv.Close()

	routes, err := (&ORS{BaseURL: srv.URL, APIKey: "test", Client: srv.Client()}).Routes(context.Background(), 7.80, 6.74, 8.3, 6.6)
	if err != nil {
		t.Fatal(err)
	}
	if calls != 2 || len(routes) != 1 || routes[0].DistanceM != 99000 {
		t.Fatalf("calls = %d, routes = %+v", calls, routes)
	}
}
