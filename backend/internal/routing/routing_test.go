package routing

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"math"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

func encodePolyline(pts []Point, precision int) string {
	factor := math.Pow(10, float64(precision))
	var b strings.Builder
	var prevLat, prevLng int64
	enc := func(v int64) {
		if v < 0 {
			v = ^(v << 1)
		} else {
			v <<= 1
		}
		for v >= 0x20 {
			b.WriteByte(byte((0x20 | (v & 0x1f)) + 63))
			v >>= 5
		}
		b.WriteByte(byte(v + 63))
	}
	for _, p := range pts {
		lat := int64(math.Round(p.Lat * factor))
		lng := int64(math.Round(p.Lng * factor))
		enc(lat - prevLat)
		enc(lng - prevLng)
		prevLat, prevLng = lat, lng
	}
	return b.String()
}

func TestDecodePolyline(t *testing.T) {
	// Google's documented example, precision 5.
	got, err := decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 5)
	if err != nil {
		t.Fatal(err)
	}
	want := []Point{{38.5, -120.2}, {40.7, -120.95}, {43.252, -126.453}}
	if len(got) != len(want) {
		t.Fatalf("got %v, want %v", got, want)
	}
	for i := range want {
		if math.Abs(got[i].Lat-want[i].Lat) > 1e-5 || math.Abs(got[i].Lng-want[i].Lng) > 1e-5 {
			t.Fatalf("pt %d = %+v, want %+v", i, got[i], want[i])
		}
	}
	if _, err := decodePolyline("abc", 5); err == nil {
		t.Fatal("truncated polyline should fail")
	}
}

// A long road is kept by its shape: every bend stays, straight stretches
// lose their middle points, and the line never strays more than the
// tolerance from the road.
func TestDownsampleKeepsTheBends(t *testing.T) {
	// 300 km north with a 2 km kink every 10 km, one point every 50 m.
	var road []Point
	for i := 0; i <= 6000; i++ {
		lat := 7.6 + float64(i)*0.00045
		lng := 6.2
		if (i/100)%2 == 1 {
			lng += 0.018 * math.Sin(float64(i%100)/100*math.Pi)
		}
		road = append(road, Point{lat, lng})
	}
	got := downsample(road, maxGeometryPoints)
	if got[0] != road[0] || got[len(got)-1] != road[len(road)-1] {
		t.Fatal("ends changed")
	}
	if len(got) >= len(road)/2 || len(got) > maxGeometryPoints {
		t.Fatalf("kept %d of %d points", len(got), len(road))
	}
	for _, p := range road {
		if d := distanceToLineM(p, got); d > simplifyToleranceM+0.5 {
			t.Fatalf("the line strays %.1f m from the road at %+v", d, p)
		}
	}
	// A straight stretch keeps only its ends.
	straight := []Point{{7.0, 6.0}, {7.1, 6.0}, {7.2, 6.0}, {7.3, 6.0}}
	if s := downsample(straight, maxGeometryPoints); len(s) != 2 {
		t.Fatalf("straight road kept %d points", len(s))
	}
	// Still capped when the road is too twisty for the tolerance alone.
	if capped := downsample(road, 50); len(capped) != 50 || capped[49] != road[len(road)-1] {
		t.Fatalf("capped to %d", len(capped))
	}
}

func TestORSRoute(t *testing.T) {
	poly := encodePolyline([]Point{{7.80, 6.74}, {7.90, 6.70}, {9.61, 6.55}}, 5)
	var gotPath, gotAuth, gotBody string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		gotPath, gotAuth = r.URL.Path, r.Header.Get("Authorization")
		raw, _ := io.ReadAll(r.Body)
		gotBody = string(raw)
		_, _ = fmt.Fprintf(w, `{"routes":[{"summary":{"distance":322456.7,"duration":12893.2},"geometry":%q}]}`, poly)
	}))
	defer srv.Close()

	ors := &ORS{BaseURL: srv.URL, APIKey: "test-key", Client: srv.Client()}
	route, err := ors.Route(context.Background(), 7.80, 6.74, 9.61, 6.55)
	if err != nil {
		t.Fatal(err)
	}
	if gotPath != "/v2/directions/driving-car" {
		t.Fatalf("path = %q", gotPath)
	}
	if gotAuth != "test-key" {
		t.Fatalf("Authorization = %q, want the raw key", gotAuth)
	}
	var body struct {
		Coordinates [][]float64 `json:"coordinates"`
	}
	if err := json.Unmarshal([]byte(gotBody), &body); err != nil {
		t.Fatalf("body = %q: %v", gotBody, err)
	}
	// ORS takes [lng, lat].
	if len(body.Coordinates) != 2 || body.Coordinates[0][0] != 6.74 || body.Coordinates[0][1] != 7.80 || body.Coordinates[1][0] != 6.55 {
		t.Fatalf("coordinates = %v", body.Coordinates)
	}
	if route.DistanceM != 322457 || route.DurationS != 12893 {
		t.Fatalf("route = %+v", route)
	}
	if len(route.Geometry) != 3 || math.Abs(route.Geometry[2].Lat-9.61) > 1e-4 || math.Abs(route.Geometry[2].Lng-6.55) > 1e-4 {
		t.Fatalf("geometry = %v", route.Geometry)
	}
}

func TestORSRouteReportsAPIError(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusForbidden)
		_, _ = w.Write([]byte(`{"error":{"code":403,"message":"Access to this API has been disallowed"}}`))
	}))
	defer srv.Close()
	ors := &ORS{BaseURL: srv.URL, APIKey: "bad", Client: srv.Client()}
	_, err := ors.Route(context.Background(), 7.8, 6.74, 9.61, 6.55)
	if err == nil || !strings.Contains(err.Error(), "403") || !strings.Contains(err.Error(), "disallowed") {
		t.Fatalf("err = %v", err)
	}
}

func TestOSRMRoute(t *testing.T) {
	var gotPath, gotQuery string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		gotPath, gotQuery = r.URL.Path, r.URL.RawQuery
		_, _ = w.Write([]byte(`{"code":"Ok","routes":[{"distance":310200.4,"duration":14000.6,"geometry":{"coordinates":[[6.74,7.80],[7.50,8.50],[6.55,9.61]]}}]}`))
	}))
	defer srv.Close()
	osrm := &OSRM{BaseURL: srv.URL + "/", Client: srv.Client()}
	route, err := osrm.Route(context.Background(), 7.80, 6.74, 9.61, 6.55)
	if err != nil {
		t.Fatal(err)
	}
	if gotPath != "/route/v1/driving/6.740000,7.800000;6.550000,9.610000" {
		t.Fatalf("path = %q", gotPath)
	}
	if !strings.Contains(gotQuery, "overview=full") || !strings.Contains(gotQuery, "geometries=geojson") {
		t.Fatalf("query = %q", gotQuery)
	}
	if route.DistanceM != 310200 || route.DurationS != 14001 || len(route.Geometry) != 3 || route.Geometry[1].Lat != 8.5 {
		t.Fatalf("route = %+v", route)
	}
}

func TestOSRMRouteReportsNoRoute(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_, _ = w.Write([]byte(`{"code":"NoRoute","message":"Impossible route between points"}`))
	}))
	defer srv.Close()
	_, err := (&OSRM{BaseURL: srv.URL, Client: srv.Client()}).Route(context.Background(), 1, 1, 2, 2)
	if err == nil || !strings.Contains(err.Error(), "Impossible route") {
		t.Fatalf("err = %v", err)
	}
}

func TestNewRouterPrefersOSRMWhenSet(t *testing.T) {
	if r := NewRouter("", "", nil); r != nil {
		t.Fatalf("router = %T, want nil when nothing is configured", r)
	}
	if r, ok := NewRouter("key", "", nil).(*ORS); !ok || r.APIKey != "key" || r.BaseURL != ORSBaseURL {
		t.Fatalf("router = %#v, want ORS with the HeiGIT base URL", r)
	}
	if r, ok := NewRouter("key", "http://osrm:5000/", nil).(*OSRM); !ok || r.BaseURL != "http://osrm:5000" {
		t.Fatalf("router = %#v, want OSRM when ROUTING_BASE_URL is set", r)
	}
}

func TestOverpassNearestSnapsToHighway(t *testing.T) {
	var gotData string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_ = r.ParseForm()
		gotData = r.PostForm.Get("data")
		_, _ = w.Write([]byte(`{"elements":[
			{"type":"way","tags":{"highway":"primary","name":"Okene Road"},"geometry":[{"lat":7.82,"lon":6.70},{"lat":7.82,"lon":6.78}]},
			{"type":"way","tags":{"highway":"trunk","ref":"A123"},"geometry":[{"lat":7.79,"lon":6.70},{"lat":7.79,"lon":6.80}]}
		]}`))
	}))
	defer srv.Close()
	o := NewOverpass(srv.URL)
	o.Client = srv.Client()
	stand, ok := o.Nearest(context.Background(), 7.795, 6.75)
	if !ok {
		t.Fatal("expected a highway")
	}
	if !strings.Contains(gotData, "around:15000,7.79500,6.75000") || !strings.Contains(gotData, "motorway|trunk|primary") {
		t.Fatalf("overpass query = %q", gotData)
	}
	// Closer to the trunk road at lat 7.79 (about 0.6 km) than the primary at 7.82 (about 2.8 km).
	if stand.Lat != 7.79 || math.Abs(stand.Lng-6.75) > 1e-6 {
		t.Fatalf("stand = %+v, want projected onto A123 at 7.79,6.75", stand)
	}
	if stand.Ref != "A123" || stand.Highway != "Trunk road" {
		t.Fatalf("stand labels = %+v, want ref A123 and trunk fallback label", stand)
	}
	if d := float64(stand.DistanceM); d < 540 || d > 570 {
		t.Fatalf("distance = %d m, want ~556 m", stand.DistanceM)
	}
}

func TestOverpassNearestPrefersNamedRoad(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_, _ = w.Write([]byte(`{"elements":[
			{"type":"way","tags":{"highway":"primary","name":"Okene Road"},"geometry":[{"lat":7.82,"lon":6.70},{"lat":7.82,"lon":6.78}]}
		]}`))
	}))
	defer srv.Close()
	o := NewOverpass(srv.URL)
	o.Client = srv.Client()
	stand, ok := o.Nearest(context.Background(), 7.82, 6.75)
	if !ok || stand.Highway != "Okene Road" || stand.Ref != "" {
		t.Fatalf("stand = %+v ok=%v", stand, ok)
	}
	if stand.DistanceM != 0 {
		t.Fatalf("distance = %d, want 0", stand.DistanceM)
	}
}

func TestOverpassNearestGivesUpQuietly(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusBadGateway)
	}))
	defer srv.Close()
	o := NewOverpass(srv.URL)
	o.Client = srv.Client()
	if _, ok := o.Nearest(context.Background(), 7.82, 6.75); ok {
		t.Fatal("expected no stand when overpass fails")
	}
	empty := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_, _ = w.Write([]byte(`{"elements":[]}`))
	}))
	defer empty.Close()
	o2 := NewOverpass(empty.URL)
	o2.Client = empty.Client()
	if _, ok := o2.Nearest(context.Background(), 7.82, 6.75); ok {
		t.Fatal("expected no stand when no highway is near")
	}
}

func TestOverpassNearestOnRouteRejectsNearbyRoadsOutsideCorridor(t *testing.T) {
	var query string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_ = r.ParseForm()
		query = r.PostForm.Get("data")
		_, _ = w.Write([]byte(`{"elements":[
			{"type":"way","tags":{"highway":"primary","name":"Near but off route"},"geometry":[{"lat":7.80,"lon":6.79},{"lat":7.80,"lon":6.80}]},
			{"type":"way","tags":{"highway":"trunk","ref":"A2"},"geometry":[{"lat":7.85,"lon":6.69},{"lat":7.85,"lon":6.71}]},
			{"type":"way","tags":{"highway":"primary","name":"Restricted road","motor_vehicle":"no"},"geometry":[{"lat":7.86,"lon":6.69},{"lat":7.86,"lon":6.71}]}
		]}`))
	}))
	defer srv.Close()
	o := NewOverpass(srv.URL)
	o.Client = srv.Client()
	route := []Point{{Lat: 7.80, Lng: 6.70}, {Lat: 7.90, Lng: 6.70}}
	stand, ok := o.NearestOnRoute(context.Background(), 7.80, 6.80, route)
	if !ok {
		t.Fatal("expected an accessible road along the route")
	}
	if stand.Ref != "A2" || stand.Lat != 7.85 {
		t.Fatalf("stand = %+v, want the on-corridor A2 segment", stand)
	}
	if strings.Contains(stand.Highway, "Restricted") || !strings.Contains(query, "trunk|primary|secondary") ||
		!strings.Contains(query, "motor_vehicle") || strings.Contains(query, "motorway|") {
		t.Fatalf("unexpected selected road/query: stand=%+v query=%q", stand, query)
	}
}

type fakeCorridorSnapper struct {
	calls  int
	stands map[string]Stand
	route  []Point
}

func (f *fakeCorridorSnapper) Nearest(_ context.Context, lat, lng float64) (Stand, bool) {
	return Stand{}, false
}

func (f *fakeCorridorSnapper) NearestOnRoute(_ context.Context, lat, lng float64, route []Point) (Stand, bool) {
	f.calls++
	f.route = append([]Point(nil), route...)
	stand, ok := f.stands[fmt.Sprintf("%.2f,%.2f", lat, lng)]
	return stand, ok
}

func TestServiceUsesRouteCorridorForMeetingPoints(t *testing.T) {
	geometry := []Point{{Lat: 7.8, Lng: 6.7}, {Lat: 8.2, Lng: 6.8}, {Lat: 9.6, Lng: 6.5}}
	router := &fakeRouter{route: Route{DistanceM: 200000, DurationS: 9000, Geometry: geometry}}
	snapper := &fakeCorridorSnapper{stands: map[string]Stand{
		"7.81,6.71": {Lat: 7.82, Lng: 6.70, Highway: "Primary road"},
		"9.61,6.51": {Lat: 9.60, Lng: 6.50, Highway: "Trunk road"},
	}}
	got, err := NewService(router, snapper).Route(context.Background(), 7.81, 6.71, 9.61, 6.51)
	if err != nil {
		t.Fatal(err)
	}
	if router.callCnt != 1 || router.calls[0] != [4]float64{7.81, 6.71, 9.61, 6.51} {
		t.Fatalf("router calls=%d args=%v; want one route from the original passenger points", router.callCnt, router.calls)
	}
	if snapper.calls != 2 || len(snapper.route) != len(geometry) || got.From.Highway != "Primary road" || got.To.Highway != "Trunk road" {
		t.Fatalf("corridor snaps=%d route=%v result=%+v", snapper.calls, snapper.route, got)
	}
}

type fakeRouter struct {
	mu      sync.Mutex
	calls   [][4]float64
	route   Route
	err     error
	callCnt int
}

func (f *fakeRouter) Route(_ context.Context, a, b, c, d float64) (Route, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.callCnt++
	f.calls = append(f.calls, [4]float64{a, b, c, d})
	return f.route, f.err
}

type fakeSnapper struct {
	mu     sync.Mutex
	calls  int
	stands map[string]Stand
}

func (f *fakeSnapper) Nearest(_ context.Context, lat, lng float64) (Stand, bool) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.calls++
	s, ok := f.stands[fmt.Sprintf("%.2f,%.2f", lat, lng)]
	return s, ok
}

func TestServiceRouteSnapsEndsAndCaches(t *testing.T) {
	router := &fakeRouter{route: Route{DistanceM: 1000, DurationS: 60, Geometry: []Point{{Lat: 1, Lng: 2}}}}
	snapper := &fakeSnapper{stands: map[string]Stand{
		"7.81,6.75": {Lat: 7.82, Lng: 6.75, Highway: "Okene Road"},
	}}
	svc := NewService(router, snapper)
	got, err := svc.Route(context.Background(), 7.81, 6.75, 9.61, 6.55)
	if err != nil {
		t.Fatal(err)
	}
	if router.callCnt != 1 {
		t.Fatalf("router calls = %d", router.callCnt)
	}
	// From snapped, to fell back to the raw coordinate (no highway found).
	if router.calls[0] != [4]float64{7.82, 6.75, 9.61, 6.55} {
		t.Fatalf("router got %v", router.calls[0])
	}
	if got.From.Highway != "Okene Road" || got.From.DistanceM != 0 {
		t.Fatalf("from = %+v", got.From)
	}
	if got.To.Lat != 9.61 || got.To.Lng != 6.55 || got.To.Highway != "" {
		t.Fatalf("to = %+v", got.To)
	}
	if got.DistanceM != 1000 || got.DurationS != 60 || len(got.Geometry) != 1 {
		t.Fatalf("result = %+v", got)
	}
	// Second call: snapped point is cached, raw fallback isn't.
	before := snapper.calls
	if _, err := svc.Route(context.Background(), 7.81, 6.75, 9.61, 6.55); err != nil {
		t.Fatal(err)
	}
	if snapper.calls-before != 1 {
		t.Fatalf("snapper calls for repeat = %d, want 1 (cached from, uncached fallback to)", snapper.calls-before)
	}
}

func TestServiceRouteErrors(t *testing.T) {
	if _, err := NewService(nil, nil).Route(context.Background(), 1, 1, 2, 2); !errors.Is(err, ErrNotConfigured) {
		t.Fatalf("err = %v, want ErrNotConfigured", err)
	}
	boom := errors.New("upstream down")
	router := &fakeRouter{err: boom}
	if _, err := NewService(router, nil).Route(context.Background(), 1, 1, 2, 2); !errors.Is(err, boom) {
		t.Fatalf("err = %v, want router error", err)
	}
}

func TestHandlerRoute(t *testing.T) {
	allow := func(h http.Handler) http.Handler { return h }
	guards := httpx.Guards{User: allow}
	mux := http.NewServeMux()
	router := &fakeRouter{route: Route{DistanceM: 5000, DurationS: 300, Geometry: []Point{{Lat: 7.8, Lng: 6.7}}}}
	NewHandler(NewService(router, nil)).Routes(mux, guards)

	cases := []struct {
		query string
		code  int
	}{
		{"", http.StatusBadRequest},
		{"from_lat=7.8&from_lng=6.7&to_lat=9.6", http.StatusBadRequest},
		{"from_lat=abc&from_lng=6.7&to_lat=9.6&to_lng=6.5", http.StatusBadRequest},
		{"from_lat=91&from_lng=6.7&to_lat=9.6&to_lng=6.5", http.StatusBadRequest},
		{"from_lat=7.8&from_lng=6.7&to_lat=9.6&to_lng=6.5", http.StatusOK},
	}
	for _, c := range cases {
		rec := httptest.NewRecorder()
		req := httptest.NewRequest(http.MethodGet, "/v1/routes?"+c.query, nil)
		mux.ServeHTTP(rec, req)
		if rec.Code != c.code {
			t.Fatalf("%q: status = %d, want %d (%s)", c.query, rec.Code, c.code, rec.Body.String())
		}
	}
	rec := httptest.NewRecorder()
	mux.ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/v1/routes?from_lat=7.8&from_lng=6.7&to_lat=9.6&to_lng=6.5", nil))
	var body Result
	if err := json.Unmarshal(rec.Body.Bytes(), &body); err != nil {
		t.Fatalf("body = %s: %v", rec.Body.String(), err)
	}
	if body.DistanceM != 5000 || body.DurationS != 300 || len(body.Geometry) != 1 || body.From.Lat != 7.8 || body.To.Lng != 6.5 {
		t.Fatalf("body = %+v", body)
	}

	// No provider configured -> 503 with a code the app can show.
	mux2 := http.NewServeMux()
	NewHandler(NewService(nil, nil)).Routes(mux2, guards)
	rec = httptest.NewRecorder()
	mux2.ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/v1/routes?from_lat=7.8&from_lng=6.7&to_lat=9.6&to_lng=6.5", nil))
	if rec.Code != http.StatusServiceUnavailable || !strings.Contains(rec.Body.String(), "routing_unavailable") {
		t.Fatalf("status = %d body = %s", rec.Code, rec.Body.String())
	}
}
