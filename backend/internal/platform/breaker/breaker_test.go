package breaker

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"net/url"
	"strings"
	"sync"
	"sync/atomic"
	"testing"
	"time"
)

type fakeClock struct {
	mu sync.Mutex
	t  time.Time
}

func newClock() *fakeClock { return &fakeClock{t: time.Date(2026, 1, 1, 9, 0, 0, 0, time.UTC)} }
func (c *fakeClock) Now() time.Time {
	c.mu.Lock()
	defer c.mu.Unlock()
	return c.t
}
func (c *fakeClock) Add(d time.Duration) {
	c.mu.Lock()
	c.t = c.t.Add(d)
	c.mu.Unlock()
}

func fail(k Kind) error { return &Failure{Kind: k, Msg: "boom"} }

// call runs one call that returns err and reports whether fn ran.
func call(b *Breaker, err error) (ran bool, got error) {
	got = b.Call(func() error { ran = true; return err })
	return
}

func TestFailureKindsOpenWithTheirCooldown(t *testing.T) {
	cases := []struct {
		name     string
		err      error
		strikes  int // failures needed
		cooldown time.Duration
	}{
		{"rate limit", fail(KindRateLimit), 1, 60 * time.Second},
		{"rate limit with Retry-After", &Failure{Kind: KindRateLimit, Msg: "x", RetryAfter: 7 * time.Second}, 1, 7 * time.Second},
		{"denied or billing", fail(KindDenied), 1, 15 * time.Minute},
		{"server errors in a row", fail(KindServer), 3, 60 * time.Second},
		{"plain network error", errors.New("connection reset"), 3, 60 * time.Second},
		{"timeout", context.DeadlineExceeded, 3, 60 * time.Second},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			clk := newClock()
			b := New("test", clk.Now)
			for i := 0; i < c.strikes; i++ {
				if b.State() != "closed" {
					t.Fatalf("opened after %d of %d failures", i, c.strikes)
				}
				call(b, c.err)
			}
			if b.State() != "open" || b.Available() {
				t.Fatalf("state = %s, want open", b.State())
			}
			clk.Add(c.cooldown - time.Millisecond)
			if b.State() != "open" {
				t.Fatalf("cool-down ended early: %s", b.State())
			}
			clk.Add(time.Millisecond)
			if b.State() != "half-open" || !b.Available() {
				t.Fatalf("state = %s, want half-open after %s", b.State(), c.cooldown)
			}
		})
	}
}

func TestServerFailuresMustBeInARow(t *testing.T) {
	b := New("test", newClock().Now)
	call(b, fail(KindServer))
	call(b, fail(KindServer))
	call(b, nil) // a good answer resets the count
	call(b, fail(KindServer))
	call(b, fail(KindServer))
	if b.State() != "closed" {
		t.Fatalf("state = %s, want closed", b.State())
	}
	call(b, fail(KindServer))
	if b.State() != "open" {
		t.Fatalf("state = %s, want open", b.State())
	}
}

func TestEmptyAndRequestErrorsAreNotFailures(t *testing.T) {
	b := New("test", newClock().Now)
	for i := 0; i < 10; i++ {
		_, err := call(b, nil) // an empty result is a nil error from the provider
		if err != nil {
			t.Fatal(err)
		}
		_, err = call(b, FromStatus("Google Geocoding", 200, "ZERO_RESULTS", "", 0))
		if err != nil {
			t.Fatalf("ZERO_RESULTS = %v, want nil", err)
		}
		_, err = call(b, FromStatus("Google Routes", 400, "INVALID_ARGUMENT", "bad point", 0))
		if !errors.Is(err, ErrNotDown) {
			t.Fatalf("400 = %v, want ErrNotDown", err)
		}
		call(b, context.Canceled)
	}
	if b.State() != "closed" {
		t.Fatalf("state = %s, want closed", b.State())
	}
}

func TestOpenRefusesWithoutRunning(t *testing.T) {
	b := New("test", newClock().Now)
	call(b, fail(KindDenied))
	ran, err := call(b, nil)
	if ran || !errors.Is(err, ErrOpen) {
		t.Fatalf("ran=%v err=%v, want refused", ran, err)
	}
}

func TestHalfOpenLetsExactlyOneProbeThrough(t *testing.T) {
	clk := newClock()
	b := New("test", clk.Now)
	call(b, fail(KindRateLimit))
	clk.Add(RateLimitCooldown)

	release := make(chan struct{})
	started := make(chan struct{})
	var ran atomic.Int32
	done := make(chan error, 1)
	go func() {
		done <- b.Call(func() error { ran.Add(1); close(started); <-release; return nil })
	}()
	<-started
	// While the probe is in flight, everyone else is refused.
	for i := 0; i < 5; i++ {
		if r, err := call(b, nil); r || !errors.Is(err, ErrOpen) {
			t.Fatalf("second caller ran=%v err=%v, want refused", r, err)
		}
	}
	close(release)
	if err := <-done; err != nil {
		t.Fatal(err)
	}
	if ran.Load() != 1 || b.State() != "closed" {
		t.Fatalf("ran=%d state=%s, want 1 and closed", ran.Load(), b.State())
	}
	if r, _ := call(b, nil); !r {
		t.Fatal("closed breaker should let calls through")
	}
}

func TestHalfOpenConcurrentCallersOnlyOneProbes(t *testing.T) {
	clk := newClock()
	b := New("test", clk.Now)
	call(b, fail(KindDenied))
	clk.Add(DeniedCooldown)
	var ran atomic.Int32
	hold := make(chan struct{})
	var wg sync.WaitGroup
	for i := 0; i < 20; i++ {
		wg.Add(1)
		go func() {
			defer wg.Done()
			_ = b.Call(func() error { ran.Add(1); <-hold; return nil })
		}()
	}
	time.Sleep(50 * time.Millisecond) // let the losers be refused
	close(hold)
	wg.Wait()
	if ran.Load() != 1 {
		t.Fatalf("%d calls reached the service, want 1", ran.Load())
	}
}

func TestFailedProbeDoublesCooldownUpToTheCap(t *testing.T) {
	clk := newClock()
	b := New("test", clk.Now)
	call(b, fail(KindRateLimit)) // 60s
	want := RateLimitCooldown
	for _, next := range []time.Duration{2 * time.Minute, 4 * time.Minute, 8 * time.Minute, 16 * time.Minute, 32 * time.Minute, time.Hour, time.Hour} {
		clk.Add(want) // cool-down over: half-open
		if b.State() != "half-open" {
			t.Fatalf("state = %s, want half-open", b.State())
		}
		call(b, fail(KindServer)) // the probe fails
		want = next
		clk.Add(want - time.Second)
		if b.State() != "open" {
			t.Fatalf("cool-down should now be %s, but state = %s", want, b.State())
		}
		clk.Add(time.Second)
		if b.State() != "half-open" {
			t.Fatalf("after %s state = %s, want half-open", want, b.State())
		}
		clk.Add(-want) // rewind so the loop's Add(want) lands on the end again
	}
}

func TestSuccessfulProbeClosesAndResetsTheCooldown(t *testing.T) {
	clk := newClock()
	b := New("test", clk.Now)
	call(b, fail(KindRateLimit))
	clk.Add(RateLimitCooldown)
	call(b, fail(KindRateLimit)) // doubled to 2 minutes
	clk.Add(2 * time.Minute)
	if _, err := call(b, nil); err != nil || b.State() != "closed" {
		t.Fatalf("err=%v state=%s, want closed", err, b.State())
	}
	call(b, fail(KindRateLimit)) // a fresh trip starts at the base again
	clk.Add(RateLimitCooldown)
	if b.State() != "half-open" {
		t.Fatalf("state = %s, want half-open after the base cool-down", b.State())
	}
}

func TestCanceledProbeFreesTheSlot(t *testing.T) {
	clk := newClock()
	b := New("test", clk.Now)
	call(b, fail(KindDenied))
	clk.Add(DeniedCooldown)
	call(b, context.Canceled)
	if b.State() != "half-open" {
		t.Fatalf("state = %s, want half-open", b.State())
	}
	if r, _ := call(b, nil); !r {
		t.Fatal("the next caller should get to probe")
	}
}

func TestPanickingProbeFreesTheSlot(t *testing.T) {
	clk := newClock()
	b := New("test", clk.Now)
	call(b, fail(KindDenied))
	clk.Add(DeniedCooldown)
	func() {
		defer func() { _ = recover() }()
		_ = b.Call(func() error { panic("oops") })
	}()
	if r, _ := call(b, nil); !r {
		t.Fatal("the next caller should get to probe")
	}
}

func TestNormalizeStripsURLAndKeepsTimeouts(t *testing.T) {
	ue := &url.Error{Op: "Get", URL: "https://maps.googleapis.com/x?key=SECRET", Err: context.DeadlineExceeded}
	got := normalize(ue)
	var f *Failure
	if !errors.As(got, &f) || f.Kind != KindServer {
		t.Fatalf("got %v, want a server failure", got)
	}
	if strings.Contains(got.Error(), "SECRET") || strings.Contains(got.Error(), "googleapis") {
		t.Fatalf("message leaks the URL: %q", got.Error())
	}
	if !strings.Contains(got.Error(), "timed out") || !errors.Is(got, context.DeadlineExceeded) {
		t.Fatalf("message = %q", got.Error())
	}
}

func TestFromStatusKinds(t *testing.T) {
	cases := []struct {
		name    string
		code    int
		status  string
		message string
		retry   time.Duration
		kind    Kind // 0: not a failure
	}{
		{"429", 429, "", "", 0, KindRateLimit},
		{"429 with Retry-After", 429, "", "", 30 * time.Second, KindRateLimit},
		{"over query limit in a 200", 200, "OVER_QUERY_LIMIT", "", 0, KindRateLimit},
		{"resource exhausted", 429, "RESOURCE_EXHAUSTED", "", 0, KindRateLimit},
		{"403", 403, "", "", 0, KindDenied},
		{"request denied in a 200", 200, "REQUEST_DENIED", "The provided API key is invalid.", 0, KindDenied},
		{"billing disabled", 200, "BILLING_DISABLED", "", 0, KindDenied},
		{"billing in the message", 400, "", "You must enable Billing on the Google Cloud Project", 0, KindDenied},
		{"permission denied", 403, "PERMISSION_DENIED", "", 0, KindDenied},
		{"bad key", 400, "INVALID_ARGUMENT", "API key not valid. Please pass a valid API key.", 0, KindDenied},
		{"500", 500, "", "", 0, KindServer},
		{"503", 503, "UNAVAILABLE", "", 0, KindServer},
		{"unknown error in a 200", 200, "UNKNOWN_ERROR", "", 0, KindServer},
		{"zero results", 200, "ZERO_RESULTS", "", 0, 0},
		{"ok", 200, "OK", "", 0, 0},
		{"bad request", 400, "INVALID_ARGUMENT", "bad coordinates", 0, 0},
		{"invalid request in a 200", 200, "INVALID_REQUEST", "", 0, 0},
	}
	for _, c := range cases {
		t.Run(c.name, func(t *testing.T) {
			err := FromStatus("Google", c.code, c.status, c.message, c.retry)
			var f *Failure
			isFailure := errors.As(err, &f)
			if c.kind == 0 {
				if isFailure {
					t.Fatalf("got failure %v, want none", err)
				}
				if err != nil && !errors.Is(err, ErrNotDown) {
					t.Fatalf("got %v, want nil or ErrNotDown", err)
				}
				return
			}
			if !isFailure || f.Kind != c.kind {
				t.Fatalf("got %v, want kind %v", err, c.kind)
			}
			if c.kind == KindRateLimit && f.RetryAfter != c.retry {
				t.Fatalf("RetryAfter = %v, want %v", f.RetryAfter, c.retry)
			}
		})
	}
}

func TestFromHTTPReadsGoogleBody(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Retry-After", "45")
		w.WriteHeader(http.StatusTooManyRequests)
		_, _ = w.Write([]byte(`{"error":{"code":429,"message":"Quota exceeded","status":"RESOURCE_EXHAUSTED"}}`))
	}))
	defer srv.Close()
	resp, err := http.Get(srv.URL)
	if err != nil {
		t.Fatal(err)
	}
	defer resp.Body.Close()
	var f *Failure
	if err := FromHTTP("Google Places", resp); !errors.As(err, &f) || f.Kind != KindRateLimit || f.RetryAfter != 45*time.Second {
		t.Fatalf("got %v", err)
	}
}

func TestParseRetryAfter(t *testing.T) {
	now := time.Date(2026, 1, 1, 9, 0, 0, 0, time.UTC)
	if got := ParseRetryAfter("120", now); got != 2*time.Minute {
		t.Fatalf("seconds: %v", got)
	}
	if got := ParseRetryAfter(now.Add(90*time.Second).UTC().Format(http.TimeFormat), now); got != 90*time.Second {
		t.Fatalf("date: %v", got)
	}
	for _, v := range []string{"", "soon", "-5", "0"} {
		if got := ParseRetryAfter(v, now); got != 0 {
			t.Fatalf("%q: %v", v, got)
		}
	}
}

func TestRetryAfterSetsTheRateLimitCooldownAndIsCapped(t *testing.T) {
	clk := newClock()
	b := New("test", clk.Now)
	call(b, &Failure{Kind: KindRateLimit, Msg: "x", RetryAfter: 5 * time.Hour})
	clk.Add(time.Hour - time.Second)
	if b.State() != "open" {
		t.Fatalf("state = %s, want open", b.State())
	}
	clk.Add(time.Second)
	if b.State() != "half-open" {
		t.Fatalf("state = %s, want half-open at the 1 hour cap", b.State())
	}
}
