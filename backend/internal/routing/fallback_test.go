package routing

import (
	"context"
	"encoding/json"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/breaker"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/mapmode"
)

type routeClock struct {
	mu sync.Mutex
	t  time.Time
}

func newRouteClock() *routeClock { return &routeClock{t: time.Date(2026, 1, 1, 9, 0, 0, 0, time.UTC)} }
func (c *routeClock) Now() time.Time {
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.t
}
func (c *routeClock) Add(d time.Duration) {
	c.mu.Lock()
	c.t = c.t.Add(d)
	c.mu.Unlock()
}

// namedRouter plans a fixed pair of routes under a provider name.
type namedRouter struct {
	name   string
	routes []Route
	err    error
	calls  atomic.Int32
}

func (f *namedRouter) ProviderName() string { return f.name }
func (f *namedRouter) Routes(context.Context, float64, float64, float64, float64) ([]Route, error) {
	f.calls.Add(1)
	if f.err != nil {
		return nil, f.err
	}
	out := make([]Route, len(f.routes))
	copy(out, f.routes)
	return out, nil
}
func (f *namedRouter) Route(ctx context.Context, a, b, c, d float64) (Route, error) {
	rs, err := f.Routes(ctx, a, b, c, d)
	if err != nil {
		return Route{}, err
	}
	return rs[0], nil
}

// Different corridors, as Google and ORS give for Lokoja to Minna.
var (
	googleRoute = Route{DistanceM: 300000, DurationS: 12000, Geometry: []Point{{7.80, 6.74}, {8.50, 6.60}, {9.61, 6.55}}}
	orsRoute    = Route{DistanceM: 320000, DurationS: 13000, Geometry: []Point{{7.80, 6.74}, {8.90, 7.10}, {9.61, 6.55}}}
)

func newFallbackRouter(clk *routeClock) (*Fallback, *namedRouter, *namedRouter, *breaker.Breaker) {
	g := &namedRouter{name: ProviderGoogle, routes: []Route{googleRoute}}
	o := &namedRouter{name: ProviderORS, routes: []Route{orsRoute}}
	br := breaker.New("test routes", clk.Now)
	return NewFallback(g, o, br), g, o, br
}

func TestGoogleRoutesAreTaggedAndORSIsNotCalled(t *testing.T) {
	f, g, o, _ := newFallbackRouter(newRouteClock())
	got, err := f.Routes(context.Background(), 7.8, 6.7, 9.6, 6.5)
	if err != nil || len(got) != 1 || got[0].Provider != "google" {
		t.Fatalf("got %+v, %v", got, err)
	}
	if g.calls.Load() != 1 || o.calls.Load() != 0 || !f.GoogleAvailable() {
		t.Fatalf("calls google=%d ors=%d available=%v", g.calls.Load(), o.calls.Load(), f.GoogleAvailable())
	}
}

func TestEveryFailureKindFallsBackToORSAndOpensItsCooldown(t *testing.T) {
	cases := []struct {
		name     string
		err      error
		repeat   int
		cooldown time.Duration
	}{
		{"rate limit", breaker.FromStatus("Google Routes", 429, "RESOURCE_EXHAUSTED", "", 0), 1, 60 * time.Second},
		{"Retry-After", breaker.FromStatus("Google Routes", 429, "", "", 25*time.Second), 1, 25 * time.Second},
		{"denied", breaker.FromStatus("Google Routes", 403, "PERMISSION_DENIED", "", 0), 1, 15 * time.Minute},
		{"billing", breaker.FromStatus("Google Routes", 400, "", "Billing is disabled", 0), 1, 15 * time.Minute},
		{"no key", breaker.NoKey("Google Routes"), 1, 15 * time.Minute},
		{"5xx", breaker.FromStatus("Google Routes", 500, "", "", 0), 3, 60 * time.Second},
		{"timeout", context.DeadlineExceeded, 3, 60 * time.Second},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			clk := newRouteClock()
			f, g, o, br := newFallbackRouter(clk)
			g.err = c.err
			for i := 0; i < c.repeat; i++ {
				got, err := f.Routes(context.Background(), 7.8, 6.7, 9.6, 6.5)
				if err != nil || got[0].Provider != "ors" {
					t.Fatalf("request %d: got %+v, %v; want an ORS route", i, got, err)
				}
			}
			if br.State() != "open" || f.GoogleAvailable() {
				t.Fatalf("breaker = %s, want open", br.State())
			}
			before := g.calls.Load()
			if _, err := f.Routes(context.Background(), 7.8, 6.7, 9.6, 6.5); err != nil || g.calls.Load() != before {
				t.Fatalf("err=%v; Google was called while open", err)
			}
			clk.Add(c.cooldown)
			if br.State() != "half-open" || !f.GoogleAvailable() {
				t.Fatalf("breaker = %s, want half-open after %s", br.State(), c.cooldown)
			}
			_ = o
		})
	}
}

func TestNoRouteIsNotAFailure(t *testing.T) {
	f, g, _, br := newFallbackRouter(newRouteClock())
	g.err = errors.Join(breaker.ErrNotDown, errors.New("no route returned"))
	for i := 0; i < 5; i++ {
		if _, err := f.Routes(context.Background(), 7.8, 6.7, 9.6, 6.5); err != nil {
			t.Fatal(err) // ORS answers this one request
		}
	}
	if br.State() != "closed" {
		t.Fatalf("breaker = %s, want closed", br.State())
	}
}

func TestHalfOpenProbeThenRecovery(t *testing.T) {
	clk := newRouteClock()
	f, g, _, br := newFallbackRouter(clk)
	g.err = breaker.FromStatus("Google Routes", 429, "", "", 0)
	_, _ = f.Routes(context.Background(), 7.8, 6.7, 9.6, 6.5)
	clk.Add(60 * time.Second)
	before := g.calls.Load()
	got, _ := f.Routes(context.Background(), 7.8, 6.7, 9.6, 6.5) // probe fails
	if g.calls.Load() != before+1 || got[0].Provider != "ors" {
		t.Fatalf("probe calls=%d provider=%s", g.calls.Load()-before, got[0].Provider)
	}
	clk.Add(2 * time.Minute) // doubled cool-down
	g.err = nil
	got, err := f.Routes(context.Background(), 7.8, 6.7, 9.6, 6.5)
	if err != nil || got[0].Provider != "google" || br.State() != "closed" {
		t.Fatalf("got %+v, %v, breaker %s", got, err, br.State())
	}
}

func TestOpenMapHeaderNeverCallsGoogle(t *testing.T) {
	f, g, o, br := newFallbackRouter(newRouteClock())
	ctx := mapmode.WithOpen(context.Background())
	got, err := f.Routes(ctx, 7.8, 6.7, 9.6, 6.5)
	if err != nil || got[0].Provider != "ors" {
		t.Fatalf("got %+v, %v", got, err)
	}
	if one, err := f.Route(ctx, 7.8, 6.7, 9.6, 6.5); err != nil || one.Provider != "ors" {
		t.Fatalf("Route: got %+v, %v", one, err)
	}
	if g.calls.Load() != 0 || o.calls.Load() != 2 || br.State() != "closed" {
		t.Fatalf("calls google=%d ors=%d breaker=%s", g.calls.Load(), o.calls.Load(), br.State())
	}
	// No open provider set up: an error, still no Google.
	only := NewFallback(g, nil, breaker.New("x", nil))
	if _, err := only.Routes(ctx, 7.8, 6.7, 9.6, 6.5); !errors.Is(err, ErrNotConfigured) || g.calls.Load() != 0 {
		t.Fatalf("err=%v google calls=%d", err, g.calls.Load())
	}
}

func TestRoutesWithKeepsTheProviderWhateverTheBreakerSays(t *testing.T) {
	f, g, o, br := newFallbackRouter(newRouteClock())
	// Break Google (denied for 15 minutes).
	g.err = breaker.FromStatus("Google Routes", 403, "", "", 0)
	_, _ = f.Routes(context.Background(), 7.8, 6.7, 9.6, 6.5)
	if br.State() != "open" {
		t.Fatalf("breaker = %s", br.State())
	}
	// Google answers again: replanning a Google route still goes to Google.
	g.err = nil
	before := o.calls.Load()
	got, err := f.RoutesWith(context.Background(), "google", 7.8, 6.7, 9.6, 6.5)
	if err != nil || got[0].Provider != "google" || RouteID(got[0]) != RouteID(googleRoute) {
		t.Fatalf("got %+v, %v", got, err)
	}
	// And a Google route never turns into an ORS route.
	g.err = breaker.FromStatus("Google Routes", 503, "", "", 0)
	if _, err := f.RoutesWith(context.Background(), "google", 7.8, 6.7, 9.6, 6.5); !errors.Is(err, ErrProviderUnavailable) {
		t.Fatalf("err = %v, want ErrProviderUnavailable", err)
	}
	if o.calls.Load() != before {
		t.Fatal("ORS was called to replace a failing Google route")
	}
	if got, err := f.RoutesWith(context.Background(), "ors", 7.8, 6.7, 9.6, 6.5); err != nil || got[0].Provider != "ors" {
		t.Fatalf("ors: got %+v, %v", got, err)
	}
	for _, name := range []string{"osrm", "nope", ""} {
		if _, err := f.RoutesWith(context.Background(), name, 7.8, 6.7, 9.6, 6.5); !errors.Is(err, ErrProviderUnavailable) {
			t.Fatalf("%q: err = %v, want ErrProviderUnavailable", name, err)
		}
	}
}

func TestRouteIDsCarryTheProvider(t *testing.T) {
	if got := TaggedID("ors", orsRoute); got != "ors:"+RouteID(orsRoute) {
		t.Fatalf("id = %s", got)
	}
	if got := TaggedID("", orsRoute); got != RouteID(orsRoute) {
		t.Fatalf("untagged id = %s", got)
	}
	for id, want := range map[string][2]string{
		"google:abc": {"google", "abc"}, "ors:abc": {"ors", "abc"}, "abc": {"", "abc"}, "": {"", ""},
	} {
		if p, h := SplitRouteID(id); p != want[0] || h != want[1] {
			t.Fatalf("SplitRouteID(%q) = %q, %q", id, p, h)
		}
	}
	if RouteID(googleRoute) == RouteID(orsRoute) {
		t.Fatal("different corridors must have different ids")
	}
}

func TestServiceTagsResultsAndJSONCarriesProvider(t *testing.T) {
	f, _, _, _ := newFallbackRouter(newRouteClock())
	svc := NewService(f, nil)
	mux := http.NewServeMux()
	allow := func(h http.Handler) http.Handler { return h }
	NewHandler(svc).Routes(mux, httpx.Guards{User: allow})

	get := func(path, header string) map[string]any {
		req := httptest.NewRequest(http.MethodGet, path+"?from_lat=7.8&from_lng=6.7&to_lat=9.6&to_lng=6.5", nil)
		if header != "" {
			req.Header.Set("X-Map", header)
		}
		rec := httptest.NewRecorder()
		mux.ServeHTTP(rec, req)
		if rec.Code != 200 {
			t.Fatalf("%s: status %d %s", path, rec.Code, rec.Body)
		}
		var out map[string]any
		if err := json.Unmarshal(rec.Body.Bytes(), &out); err != nil {
			t.Fatal(err)
		}
		return out
	}
	one := get("/v1/routes", "")
	if one["provider"] != "google" || one["id"] != "google:"+RouteID(googleRoute) {
		t.Fatalf("routes: %v", one)
	}
	alts := get("/v1/routes/alternatives", "")["routes"].([]any)[0].(map[string]any)
	if alts["provider"] != "google" || !strings.HasPrefix(alts["id"].(string), "google:") {
		t.Fatalf("alternatives: %v", alts)
	}
	open := get("/v1/routes", "open")
	if open["provider"] != "ors" || open["id"] != "ors:"+RouteID(orsRoute) {
		t.Fatalf("X-Map open: %v", open)
	}
	if !svc.GoogleAvailable() {
		t.Fatal("GoogleAvailable = false")
	}
}

func TestPlainRoutersAreTaggedWithTheirOwnName(t *testing.T) {
	o := &namedRouter{name: ProviderORS, routes: []Route{orsRoute}}
	res, err := NewService(o, nil).Alternatives(context.Background(), 7.8, 6.7, 9.6, 6.5)
	if err != nil || res[0].Provider != "ors" || res[0].ID != "ors:"+RouteID(orsRoute) {
		t.Fatalf("got %+v, %v", res, err)
	}
	if NewService(o, nil).GoogleAvailable() {
		t.Fatal("a plain ORS service must not claim Google")
	}
	// A router that names nobody keeps the old untagged ids.
	res, err = NewService(&namedRouter{routes: []Route{orsRoute}}, nil).Alternatives(context.Background(), 7.8, 6.7, 9.6, 6.5)
	if err != nil || res[0].Provider != "" || res[0].ID != RouteID(orsRoute) {
		t.Fatalf("got %+v, %v", res, err)
	}
}

func TestGoogleRoutesProviderClassifiesRealAnswers(t *testing.T) {
	cases := []struct {
		name    string
		status  int
		headers map[string]string
		body    string
		kind    breaker.Kind // 0: not a failure
		retry   time.Duration
	}{
		{"429", 429, map[string]string{"Retry-After": "12"}, `{"error":{"status":"RESOURCE_EXHAUSTED"}}`, breaker.KindRateLimit, 12 * time.Second},
		{"403", 403, nil, `{"error":{"status":"PERMISSION_DENIED"}}`, breaker.KindDenied, 0},
		{"503", 503, nil, `down`, breaker.KindServer, 0},
		{"no route", 200, nil, `{}`, 0, 0},
		{"bad request", 400, nil, `{"error":{"status":"INVALID_ARGUMENT","message":"bad point"}}`, 0, 0},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
				for k, v := range c.headers {
					w.Header().Set(k, v)
				}
				w.WriteHeader(c.status)
				_, _ = w.Write([]byte(c.body))
			}))
			defer srv.Close()
			old := googleRoutesURL
			googleRoutesURL = srv.URL
			defer func() { googleRoutesURL = old }()
			g := NewGoogleRoutes("test-key", srv.Client())
			for _, call := range []func() error{
				func() error { _, err := g.Routes(context.Background(), 7.8, 6.7, 9.6, 6.5); return err },
				func() error { _, err := g.Route(context.Background(), 7.8, 6.7, 9.6, 6.5); return err },
			} {
				err := call()
				var f *breaker.Failure
				if c.kind == 0 {
					if err == nil || errors.As(err, &f) || !errors.Is(err, breaker.ErrNotDown) {
						t.Fatalf("got %v, want an error that is not a failure", err)
					}
					continue
				}
				if !errors.As(err, &f) || f.Kind != c.kind || f.RetryAfter != c.retry {
					t.Fatalf("got %v, want kind %v retry %v", err, c.kind, c.retry)
				}
			}
		})
	}
	if _, err := NewGoogleRoutes("", nil).Routes(context.Background(), 7.8, 6.7, 9.6, 6.5); err == nil {
		t.Fatal("no key should be an error")
	}
}
