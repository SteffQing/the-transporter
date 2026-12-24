package geo

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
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

type testClock struct {
	mu sync.Mutex
	t  time.Time
}

func newTestClock() *testClock { return &testClock{t: time.Date(2026, 1, 1, 9, 0, 0, 0, time.UTC)} }
func (c *testClock) Now() time.Time {
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.t
}
func (c *testClock) Add(d time.Duration) {
	c.mu.Lock()
	c.t = c.t.Add(d)
	c.mu.Unlock()
}

// fakeGoogle stands in for Google: one pass, answers set by the test.
type fakeGoogle struct {
	places  []Place
	err     error // returned by Search and Reverse when set
	reverse Place
	calls   atomic.Int32
}

func (f *fakeGoogle) SinglePassSearch() bool { return true }
func (f *fakeGoogle) Search(context.Context, string, int, *float64, *float64) ([]Place, error) {
	f.calls.Add(1)
	if f.err != nil {
		return nil, f.err
	}
	return f.places, nil
}
func (f *fakeGoogle) Reverse(context.Context, float64, float64) (Place, error) {
	f.calls.Add(1)
	if f.err != nil {
		return Place{}, f.err
	}
	return f.reverse, nil
}

var (
	gLokoja = Place{Name: "Lokoja (Google)", State: "Kogi", Lat: 7.80, Lng: 6.74}
	oLokoja = Place{Name: "Lokoja (open)", State: "Kogi", Lat: 7.81, Lng: 6.75}
)

func newFallbackService(g *fakeGoogle, open *fakeGeocoder, clk *testClock) (*Service, *breaker.Breaker) {
	br := breaker.New("test places", clk.Now)
	return NewService(g, nil).SetFallback(open, br), br
}

func names(ps []Place) string {
	var out []string
	for _, p := range ps {
		out = append(out, p.Name)
	}
	return strings.Join(out, ",")
}

func TestGoogleAnswersWhileItIsHealthy(t *testing.T) {
	g := &fakeGoogle{places: []Place{gLokoja}}
	open := &fakeGeocoder{national: []Place{oLokoja}}
	svc, _ := newFallbackService(g, open, newTestClock())
	got, err := svc.Search(context.Background(), "lokoja", nil, nil)
	if err != nil || names(got) != "Lokoja (Google)" {
		t.Fatalf("got %v, %v", got, err)
	}
	if len(open.calls) != 0 {
		t.Fatalf("fallback called %d times, want 0", len(open.calls))
	}
	if !svc.GoogleAvailable() {
		t.Fatal("GoogleAvailable = false, want true")
	}
}

func TestEveryFailureKindFallsBackInTheSameRequestAndOpensItsCooldown(t *testing.T) {
	cases := []struct {
		name     string
		err      error
		repeat   int
		cooldown time.Duration
	}{
		{"rate limit", breaker.FromStatus("Google Places", 429, "RESOURCE_EXHAUSTED", "", 0), 1, 60 * time.Second},
		{"Retry-After", breaker.FromStatus("Google Places", 429, "", "", 20*time.Second), 1, 20 * time.Second},
		{"denied", breaker.FromStatus("Google Places", 403, "PERMISSION_DENIED", "", 0), 1, 15 * time.Minute},
		{"billing", breaker.FromStatus("Google Geocoding", 200, "REQUEST_DENIED", "You must enable Billing", 0), 1, 15 * time.Minute},
		{"no key", breaker.NoKey("Google Places"), 1, 15 * time.Minute},
		{"5xx", breaker.FromStatus("Google Places", 503, "", "", 0), 3, 60 * time.Second},
		{"timeout", context.DeadlineExceeded, 3, 60 * time.Second},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			clk := newTestClock()
			g := &fakeGoogle{err: c.err}
			open := &fakeGeocoder{national: []Place{oLokoja}}
			svc, br := newFallbackService(g, open, clk)
			for i := 0; i < c.repeat; i++ {
				got, err := svc.Search(context.Background(), "lokoja", nil, nil)
				if err != nil || names(got) != "Lokoja (open)" {
					t.Fatalf("request %d: got %v, %v; want the open answer", i, got, err)
				}
			}
			if br.State() != "open" || svc.GoogleAvailable() {
				t.Fatalf("breaker = %s, want open", br.State())
			}
			before := g.calls.Load()
			if _, err := svc.Search(context.Background(), "lokoja", nil, nil); err != nil {
				t.Fatal(err)
			}
			if g.calls.Load() != before {
				t.Fatal("Google was called while the breaker was open")
			}
			clk.Add(c.cooldown)
			if br.State() != "half-open" || !svc.GoogleAvailable() {
				t.Fatalf("breaker = %s after %s, want half-open", br.State(), c.cooldown)
			}
		})
	}
}

func TestEmptyGoogleResultIsNotAFailureAndNeverFallsBack(t *testing.T) {
	g := &fakeGoogle{places: nil} // ZERO_RESULTS
	open := &fakeGeocoder{national: []Place{oLokoja}}
	svc, br := newFallbackService(g, open, newTestClock())
	for i := 0; i < 5; i++ {
		got, err := svc.Search(context.Background(), "zzzz", nil, nil)
		if err != nil || len(got) != 0 {
			t.Fatalf("got %v, %v; want an empty list", got, err)
		}
	}
	if br.State() != "closed" || len(open.calls) != 0 {
		t.Fatalf("breaker=%s fallback calls=%d, want closed and none", br.State(), len(open.calls))
	}
}

func TestHalfOpenSendsOneRealRequestThenRecovers(t *testing.T) {
	clk := newTestClock()
	g := &fakeGoogle{err: breaker.FromStatus("Google Places", 429, "", "", 0), places: []Place{gLokoja}}
	open := &fakeGeocoder{national: []Place{oLokoja}}
	svc, br := newFallbackService(g, open, clk)
	_, _ = svc.Search(context.Background(), "lokoja", nil, nil) // opens for 60s
	clk.Add(60 * time.Second)

	// The probe fails: back open for 120s, the same request still gets an answer.
	got, err := svc.Search(context.Background(), "lokoja", nil, nil)
	if err != nil || names(got) != "Lokoja (open)" {
		t.Fatalf("got %v, %v", got, err)
	}
	clk.Add(119 * time.Second)
	if br.State() != "open" {
		t.Fatalf("breaker = %s, want open for the doubled 120s", br.State())
	}
	clk.Add(time.Second)

	// Google is back: the probe succeeds and the breaker closes.
	g.err = nil
	got, err = svc.Search(context.Background(), "lokoja", nil, nil)
	if err != nil || names(got) != "Lokoja (Google)" || br.State() != "closed" {
		t.Fatalf("got %v, %v, breaker %s", got, err, br.State())
	}
}

func TestOpenMapHeaderNeverCallsGoogle(t *testing.T) {
	g := &fakeGoogle{places: []Place{gLokoja}, reverse: Place{Name: "Google town"}}
	open := &fakeGeocoder{national: []Place{oLokoja}, reverse: Place{Name: "Open town"}}
	svc, br := newFallbackService(g, open, newTestClock())
	ctx := mapmode.WithOpen(context.Background())
	got, err := svc.Search(ctx, "lokoja", nil, nil)
	if err != nil || names(got) != "Lokoja (open)" {
		t.Fatalf("got %v, %v", got, err)
	}
	p, err := svc.Reverse(ctx, 7.8, 6.7)
	if err != nil || p.Name != "Open town" {
		t.Fatalf("reverse = %v, %v", p, err)
	}
	if g.calls.Load() != 0 || br.State() != "closed" {
		t.Fatalf("Google called %d times (breaker %s), want 0", g.calls.Load(), br.State())
	}
}

func TestOpenMapHeaderThroughTheHandler(t *testing.T) {
	g := &fakeGoogle{places: []Place{gLokoja}}
	open := &fakeGeocoder{national: []Place{oLokoja}}
	svc, _ := newFallbackService(g, open, newTestClock())
	mux := http.NewServeMux()
	allow := func(h http.Handler) http.Handler { return h }
	NewHandler(svc).Routes(mux, httpx.Guards{User: allow})

	get := func(header string) string {
		req := httptest.NewRequest(http.MethodGet, "/v1/places/search?q=lokoja", nil)
		if header != "" {
			req.Header.Set("X-Map", header)
		}
		rec := httptest.NewRecorder()
		mux.ServeHTTP(rec, req)
		var body struct{ Results []Place }
		if err := json.Unmarshal(rec.Body.Bytes(), &body); err != nil || rec.Code != 200 {
			t.Fatalf("status %d body %s", rec.Code, rec.Body)
		}
		return names(body.Results)
	}
	if got := get("open"); got != "Lokoja (open)" || g.calls.Load() != 0 {
		t.Fatalf("X-Map open: got %q, Google calls %d", got, g.calls.Load())
	}
	if got := get("google"); got != "Lokoja (Google)" {
		t.Fatalf("X-Map google: got %q", got)
	}
	if got := get(""); got != "Lokoja (Google)" {
		t.Fatalf("no header: got %q", got)
	}
}

func TestReverseFallsBackWhenGoogleIsDown(t *testing.T) {
	g := &fakeGoogle{err: breaker.FromStatus("Google Geocoding", 200, "OVER_QUERY_LIMIT", "", 0)}
	open := &fakeGeocoder{reverse: Place{Name: "Open town", State: "Kogi"}}
	svc, br := newFallbackService(g, open, newTestClock())
	p, err := svc.Reverse(context.Background(), 7.8, 6.7)
	if err != nil || p.Name != "Open town" || br.State() != "open" {
		t.Fatalf("got %v, %v, breaker %s", p, err, br.State())
	}
	// Open now: Google is skipped.
	before := g.calls.Load()
	if _, err := svc.Reverse(context.Background(), 7.8, 6.7); err != nil || g.calls.Load() != before {
		t.Fatalf("err=%v, Google calls %d -> %d", err, before, g.calls.Load())
	}
}

func TestWithoutAFallbackGoogleErrorsReachTheCaller(t *testing.T) {
	g := &fakeGoogle{err: breaker.FromStatus("Google Places", 503, "", "", 0)}
	svc := NewService(g, nil).SetFallback(nil, breaker.New("test", nil))
	if _, err := svc.Search(context.Background(), "lokoja", nil, nil); !errors.Is(err, ErrUnavailable) {
		t.Fatalf("err = %v, want ErrUnavailable", err)
	}
}

func TestACancelledRequestDoesNotCountAgainstGoogle(t *testing.T) {
	g := &fakeGoogle{err: context.Canceled}
	open := &fakeGeocoder{national: []Place{oLokoja}}
	svc, br := newFallbackService(g, open, newTestClock())
	for i := 0; i < 5; i++ {
		_, _ = svc.Search(context.Background(), "lokoja", nil, nil)
	}
	if br.State() != "closed" || len(open.calls) != 0 {
		t.Fatalf("breaker=%s fallback calls=%d, want closed and none", br.State(), len(open.calls))
	}
}

func TestServiceWithoutGoogleIsNotGoogleAvailable(t *testing.T) {
	if NewService(&fakeGeocoder{}, nil).GoogleAvailable() {
		t.Fatal("a plain service must not claim Google")
	}
	if NewService(nil, nil).SetFallback(&fakeGeocoder{}, breaker.New("x", nil)).GoogleAvailable() {
		t.Fatal("a service with no Google provider must not claim Google")
	}
}

// ---- the real Google provider against a fake server ----

func googleServer(t *testing.T, status int, headers map[string]string, body string) *httptest.Server {
	t.Helper()
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		for k, v := range headers {
			w.Header().Set(k, v)
		}
		w.WriteHeader(status)
		_, _ = fmt.Fprint(w, body)
	}))
	t.Cleanup(srv.Close)
	return srv
}

func useGoogleURLs(t *testing.T, places, geocode string) {
	t.Helper()
	op, og := googlePlacesURL, googleGeocodeURL
	googlePlacesURL, googleGeocodeURL = places, geocode
	t.Cleanup(func() { googlePlacesURL, googleGeocodeURL = op, og })
}

func TestGoogleProviderClassifiesRealAnswers(t *testing.T) {
	cases := []struct {
		name    string
		status  int
		headers map[string]string
		body    string
		kind    breaker.Kind // 0: not a failure
		retry   time.Duration
	}{
		{"429", 429, map[string]string{"Retry-After": "30"}, `{"error":{"status":"RESOURCE_EXHAUSTED"}}`, breaker.KindRateLimit, 30 * time.Second},
		{"403", 403, nil, `{"error":{"status":"PERMISSION_DENIED","message":"blocked"}}`, breaker.KindDenied, 0},
		{"billing in a 400", 400, nil, `{"error":{"message":"This API requires billing to be enabled"}}`, breaker.KindDenied, 0},
		{"500", 500, nil, ``, breaker.KindServer, 0},
		{"empty result", 200, nil, `{}`, 0, 0},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			srv := googleServer(t, c.status, c.headers, c.body)
			useGoogleURLs(t, srv.URL, srv.URL)
			p := NewGooglePlaces("test-key")
			p.Client = srv.Client()
			got, err := p.Search(context.Background(), "lokoja", 8, nil, nil)
			var f *breaker.Failure
			isFailure := errors.As(err, &f)
			if c.kind == 0 {
				if err != nil || len(got) != 0 {
					t.Fatalf("got %v, %v; want an empty result", got, err)
				}
				return
			}
			if !isFailure || f.Kind != c.kind || f.RetryAfter != c.retry {
				t.Fatalf("got %v, want kind %v retry %v", err, c.kind, c.retry)
			}
		})
	}
}

func TestGoogleReverseReportsBodyStatusErrors(t *testing.T) {
	for _, c := range []struct {
		name, body string
		kind       breaker.Kind
	}{
		{"request denied", `{"status":"REQUEST_DENIED","error_message":"The provided API key is invalid."}`, breaker.KindDenied},
		{"billing", `{"status":"REQUEST_DENIED","error_message":"You must enable Billing on the Google Cloud Project"}`, breaker.KindDenied},
		{"over query limit", `{"status":"OVER_QUERY_LIMIT"}`, breaker.KindRateLimit},
		{"unknown error", `{"status":"UNKNOWN_ERROR"}`, breaker.KindServer},
	} {
		t.Run(c.name, func(t *testing.T) {
			srv := googleServer(t, 200, nil, c.body)
			useGoogleURLs(t, srv.URL, srv.URL)
			p := NewGooglePlaces("test-key")
			p.Client = srv.Client()
			place, err := p.Reverse(context.Background(), 7.8, 6.7)
			var f *breaker.Failure
			if !errors.As(err, &f) || f.Kind != c.kind {
				t.Fatalf("got %v, %v; want a %v failure, not an empty place", place, err, c.kind)
			}
		})
	}
	// Nothing at that spot is an empty place, not an error.
	srv := googleServer(t, 200, nil, `{"status":"ZERO_RESULTS","results":[]}`)
	useGoogleURLs(t, srv.URL, srv.URL)
	p := NewGooglePlaces("test-key")
	p.Client = srv.Client()
	if place, err := p.Reverse(context.Background(), 7.8, 6.7); err != nil || place.Name != "" {
		t.Fatalf("ZERO_RESULTS: got %v, %v", place, err)
	}
}

func TestGoogleNetworkErrorsDoNotLeakTheKey(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {}))
	url := srv.URL
	srv.Close() // nothing is listening now
	useGoogleURLs(t, url, url)
	p := NewGooglePlaces("SECRET-KEY")
	_, err := p.Reverse(context.Background(), 7.8, 6.7)
	if err == nil {
		t.Fatal("want an error")
	}
	if strings.Contains(err.Error(), "SECRET-KEY") {
		t.Fatalf("error leaks the key: %v", err)
	}
	if _, err := (&GooglePlaces{Client: http.DefaultClient}).Search(context.Background(), "x", 5, nil, nil); err == nil {
		t.Fatal("no key should be an error")
	}
}

func TestEndToEndGoogleDeniedFallsBackThroughTheRealProvider(t *testing.T) {
	srv := googleServer(t, 403, nil, `{"error":{"status":"PERMISSION_DENIED"}}`)
	useGoogleURLs(t, srv.URL, srv.URL)
	p := NewGooglePlaces("test-key")
	p.Client = srv.Client()
	clk := newTestClock()
	open := &fakeGeocoder{national: []Place{oLokoja}}
	br := breaker.New("test places", clk.Now)
	svc := NewService(p, nil).SetFallback(open, br)
	got, err := svc.Search(context.Background(), "lokoja", nil, nil)
	if err != nil || names(got) != "Lokoja (open)" || br.State() != "open" {
		t.Fatalf("got %v, %v, breaker %s", got, err, br.State())
	}
}
