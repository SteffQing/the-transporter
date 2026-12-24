package trip

import (
	"context"
	"errors"
	"math"
	"net/http"
	"sync/atomic"
	"testing"

	"github.com/steffqing/the-transporter/backend/internal/platform/breaker"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/pricing"
	"github.com/steffqing/the-transporter/backend/internal/routing"
)

// namedRouter is one routing provider with a fixed route and a name.
type namedRouter struct {
	name  string
	route routing.Route
	err   error
	calls atomic.Int32
}

func (n *namedRouter) ProviderName() string { return n.name }
func (n *namedRouter) Routes(context.Context, float64, float64, float64, float64) ([]routing.Route, error) {
	n.calls.Add(1)
	if n.err != nil {
		return nil, n.err
	}
	return []routing.Route{n.route}, nil
}
func (n *namedRouter) Route(ctx context.Context, a, b, c, d float64) (routing.Route, error) {
	rs, err := n.Routes(ctx, a, b, c, d)
	if err != nil {
		return routing.Route{}, err
	}
	return rs[0], nil
}

// Google and ORS plan different corridors between the same two towns.
var (
	googleCorridor = routing.Route{DistanceM: 300000, DurationS: 12000, Geometry: []routing.Point{{Lat: 9.0, Lng: 7.0}, {Lat: 8.5, Lng: 6.6}, {Lat: 8.0, Lng: 6.0}}}
	orsCorridor    = routing.Route{DistanceM: 320000, DurationS: 13000, Geometry: []routing.Point{{Lat: 9.0, Lng: 7.0}, {Lat: 8.9, Lng: 7.1}, {Lat: 8.0, Lng: 6.0}}}
	legPoints      = []LatLng{{Lat: 9.0, Lng: 7.0}, {Lat: 8.0, Lng: 6.0}}
)

func googleFirst() (*Service, *namedRouter, *namedRouter) {
	g := &namedRouter{name: routing.ProviderGoogle, route: googleCorridor}
	o := &namedRouter{name: routing.ProviderORS, route: orsCorridor}
	return &Service{router: routing.NewFallback(g, o, breaker.New("test", nil))}, g, o
}

func wantRouteProviderChanged(t *testing.T, err error) {
	t.Helper()
	var he *httpx.Error
	if !errors.As(err, &he) || he.Status != http.StatusConflict || he.Code != "route_provider_changed" ||
		he.Message != "The map service changed. Pick your route again." {
		t.Fatalf("got %v, want the 409 route_provider_changed", err)
	}
}

func TestPublishReplansWithTheProviderThatMadeTheRoute(t *testing.T) {
	s, g, o := googleFirst()

	// An ORS route is replanned with ORS even though Google is the first choice.
	got, _, err := s.planRoute(context.Background(), legPoints, 0, routing.TaggedID("ors", orsCorridor))
	if err != nil || int(math.Round(got.total)) != 320000 {
		t.Fatalf("ors route: total=%v err=%v", got, err)
	}
	if g.calls.Load() != 0 || o.calls.Load() != 1 {
		t.Fatalf("calls google=%d ors=%d, want 0 and 1", g.calls.Load(), o.calls.Load())
	}

	// And a Google route with Google, even though the first call above went to ORS.
	got, _, err = s.planRoute(context.Background(), legPoints, 0, routing.TaggedID("google", googleCorridor))
	if err != nil || int(math.Round(got.total)) != 300000 || len(got.pts) != 3 || got.pts[1] != (LatLng{Lat: 8.5, Lng: 6.6}) {
		t.Fatalf("google route: %+v err=%v", got, err)
	}
}

func TestPublishIgnoresAnOpenBreakerForATaggedRoute(t *testing.T) {
	br := breaker.New("test", nil)
	_ = br.Call(func() error { return breaker.FromStatus("Google Routes", 403, "", "", 0) }) // denied: open for 15 minutes
	if br.Available() {
		t.Fatal("breaker should be open")
	}
	g := &namedRouter{name: routing.ProviderGoogle, route: googleCorridor}
	o := &namedRouter{name: routing.ProviderORS, route: orsCorridor}
	s := &Service{router: routing.NewFallback(g, o, br)}
	if _, _, err := s.planRoute(context.Background(), legPoints, 0, routing.TaggedID("google", googleCorridor)); err != nil {
		t.Fatalf("a Google route must replan with Google while the breaker is open: %v", err)
	}
}

func TestPublishAnswers409WhenTheTaggedProviderIsDown(t *testing.T) {
	s, g, o := googleFirst()
	g.err = errors.New("Google is down")
	_, _, err := s.planRoute(context.Background(), legPoints, 0, routing.TaggedID("google", googleCorridor))
	wantRouteProviderChanged(t, err)
	if o.calls.Load() != 0 {
		t.Fatal("ORS must not quietly replace a Google route")
	}

	// The same through Publish, as the driver's request.
	s.gate, s.cfg = openGate{}, Config{Rates: pricing.Rates{MaxKoboPerKm: 15000}}
	in := validPublish()
	in.RouteID = routing.TaggedID("google", googleCorridor)
	_, err = s.Publish(context.Background(), "driver-1", in)
	wantRouteProviderChanged(t, err)

	// A provider that is not set up at all counts as down.
	s2, _, _ := googleFirst()
	_, _, err = s2.planRoute(context.Background(), legPoints, 0, routing.TaggedID("osrm", orsCorridor))
	wantRouteProviderChanged(t, err)
}

func TestTaggedRouteOnASingleProviderRouter(t *testing.T) {
	ors := &namedRouter{name: routing.ProviderORS, route: orsCorridor}
	s := &Service{router: ors}
	if _, _, err := s.planRoute(context.Background(), legPoints, 0, routing.TaggedID("ors", orsCorridor)); err != nil {
		t.Fatal(err)
	}
	// An id from Google while only ORS is set up: the corridor can't be kept.
	_, _, err := s.planRoute(context.Background(), legPoints, 0, routing.TaggedID("google", googleCorridor))
	wantRouteProviderChanged(t, err)
	// ORS itself failing is a plain routing outage, as before.
	ors.err = errors.New("down")
	_, _, err = s.planRoute(context.Background(), legPoints, 0, routing.TaggedID("ors", orsCorridor))
	if httpStatus(err) != http.StatusServiceUnavailable {
		t.Fatalf("got %v, want 503", err)
	}
}

func TestTaggedRouteThatChangedIsA400(t *testing.T) {
	s, _, _ := googleFirst()
	_, _, err := s.planRoute(context.Background(), legPoints, 0, routing.TaggedID("google", orsCorridor))
	if httpStatus(err) != http.StatusBadRequest {
		t.Fatalf("got %v, want 400", err)
	}
}

func TestUntaggedRouteIDsKeepTheOldBehaviour(t *testing.T) {
	s, g, o := googleFirst()
	got, _, err := s.planRoute(context.Background(), legPoints, 0, routing.RouteID(googleCorridor))
	if err != nil || int(math.Round(got.total)) != 300000 {
		t.Fatalf("got %v, %v", got, err)
	}
	if g.calls.Load() != 1 || o.calls.Load() != 0 {
		t.Fatalf("untagged ids use the normal Google-first path: google=%d ors=%d", g.calls.Load(), o.calls.Load())
	}
	// With Google down the normal path falls back; the old id then no longer matches.
	g.err = errors.New("down")
	if _, _, err := s.planRoute(context.Background(), legPoints, 0, routing.RouteID(googleCorridor)); httpStatus(err) != http.StatusBadRequest {
		t.Fatalf("got %v, want the old 400 'route has changed'", err)
	}
	// And a plain index still works on the fallback.
	if _, _, err := s.planRoute(context.Background(), legPoints, 0, ""); err != nil {
		t.Fatal(err)
	}
}
