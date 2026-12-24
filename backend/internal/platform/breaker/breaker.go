// Package breaker is a small circuit breaker for a paid outside service
// (Google Places, Google Routes). While the service is failing, callers skip
// it and use a fallback instead of waiting for it to fail again.
//
// States:
//   - closed: every call goes through.
//   - open: calls are refused until the cool-down ends.
//   - half-open: the cool-down ended; exactly one real call (the probe) is let
//     through. If it works the breaker closes. If it fails the breaker opens
//     again with double the last cool-down, up to MaxCooldown.
package breaker

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"net"
	"net/url"
	"sync"
	"time"
)

// Cool-downs and limits.
const (
	RateLimitCooldown = 60 * time.Second // rate limit, when the service sends no Retry-After
	DeniedCooldown    = 15 * time.Minute // key denied or billing off
	ServerCooldown    = 60 * time.Second // after ServerStrikes failures in a row
	ServerStrikes     = 3                // 5xx or timeouts in a row that open the breaker
	MaxCooldown       = time.Hour
)

// Kind says why a call counts as "the service is down".
type Kind int

const (
	KindServer    Kind = iota + 1 // 5xx, timeout, network error
	KindRateLimit                 // 429, OVER_QUERY_LIMIT, RESOURCE_EXHAUSTED
	KindDenied                    // 403, REQUEST_DENIED, billing, no key
)

func (k Kind) String() string {
	switch k {
	case KindServer:
		return "server error or timeout"
	case KindRateLimit:
		return "rate limit"
	case KindDenied:
		return "denied or billing"
	}
	return "unknown"
}

// Failure is an error that counts against the service's health.
type Failure struct {
	Kind       Kind
	Msg        string
	RetryAfter time.Duration // rate limit only; 0 when the service sent none
	Err        error         // the cause, without any URL (URLs can hold API keys)
}

func (f *Failure) Error() string { return f.Msg }
func (f *Failure) Unwrap() error { return f.Err }

// ErrOpen is returned by Call when the breaker refused the call.
var ErrOpen = errors.New("service is cooling down after errors")

// ErrNotDown marks an error that says nothing bad about the service's health:
// the service answered, the request itself was the problem (a bad request, an
// empty result). It is not a failure and may close a half-open breaker.
var ErrNotDown = errors.New("service answered")

// Canceled reports whether err is only the caller giving up.
func Canceled(err error) bool { return errors.Is(err, context.Canceled) }

// Breaker is safe for concurrent use.
type Breaker struct {
	name string
	now  func() time.Time

	mu       sync.Mutex
	open     bool          // open or half-open
	until    time.Time     // end of the cool-down
	cooldown time.Duration // the cool-down in force, doubled when a probe fails
	probing  bool          // the half-open probe is in flight
	strikes  int           // server failures in a row while closed
}

// New makes a closed breaker. now is the clock; nil means time.Now.
func New(name string, now func() time.Time) *Breaker {
	if now == nil {
		now = time.Now
	}
	return &Breaker{name: name, now: now}
}

// Available reports whether a call would be let through: closed, or
// half-open. It does not take the probe.
func (b *Breaker) Available() bool {
	b.mu.Lock()
	defer b.mu.Unlock()
	return !b.open || !b.now().Before(b.until)
}

// State is "closed", "open" or "half-open".
func (b *Breaker) State() string {
	b.mu.Lock()
	defer b.mu.Unlock()
	switch {
	case !b.open:
		return "closed"
	case b.now().Before(b.until):
		return "open"
	}
	return "half-open"
}

// Call runs fn when the breaker allows it and records how it went. When the
// breaker refuses it returns ErrOpen without running fn. The returned error is
// fn's own, except that a counted failure is always a *Failure with no URL in
// its message.
func (b *Breaker) Call(fn func() error) error {
	probe, err := b.allow()
	if err != nil {
		return err
	}
	var out error
	finished := false
	defer func() {
		if !finished { // fn panicked: free the probe slot and let the panic go on
			b.record(probe, nil, false)
		}
	}()
	out = normalize(fn())
	finished = true
	b.record(probe, out, true)
	return out
}

func (b *Breaker) allow() (probe bool, err error) {
	b.mu.Lock()
	defer b.mu.Unlock()
	if !b.open {
		return false, nil
	}
	if b.now().Before(b.until) || b.probing {
		return false, ErrOpen
	}
	b.probing = true
	return true, nil
}

// normalize turns every error that counts against the service into a *Failure
// and leaves the rest as they are.
func normalize(err error) error {
	if err == nil || Canceled(err) || errors.Is(err, ErrNotDown) {
		return err
	}
	var f *Failure
	if errors.As(err, &f) {
		return err
	}
	cause := StripURL(err)
	msg := cause.Error()
	var nerr net.Error
	if errors.Is(err, context.DeadlineExceeded) || (errors.As(err, &nerr) && nerr.Timeout()) {
		msg = "timed out: " + msg
	}
	return &Failure{Kind: KindServer, Msg: msg, Err: cause}
}

// StripURL removes the request URL from a net/http error. The URL can carry an
// API key in its query, and must never reach a log.
func StripURL(err error) error {
	var ue *url.Error
	if errors.As(err, &ue) && ue.Err != nil {
		return ue.Err
	}
	return err
}

func (b *Breaker) record(probe bool, err error, ran bool) {
	b.mu.Lock()
	defer b.mu.Unlock()
	if probe {
		b.probing = false
	}
	if !ran || err != nil && Canceled(err) {
		return // nothing learned
	}
	var f *Failure
	if err == nil || !errors.As(err, &f) {
		// The service answered. Only the probe closes an open breaker; a call
		// that started before it opened tells us nothing new.
		b.strikes = 0
		if probe {
			b.open, b.cooldown = false, 0
			slog.Info("map service is back", "service", b.name)
		}
		return
	}
	switch {
	case probe:
		next := b.cooldown * 2
		if next <= 0 {
			next = ServerCooldown
		}
		b.trip(f, min(next, MaxCooldown), "still failing")
	case b.open:
		// A call from before the breaker opened; already counted.
	case f.Kind == KindRateLimit:
		d := RateLimitCooldown
		if f.RetryAfter > 0 {
			d = min(f.RetryAfter, MaxCooldown)
		}
		b.trip(f, d, "")
	case f.Kind == KindDenied:
		b.trip(f, DeniedCooldown, "")
	default:
		b.strikes++
		if b.strikes >= ServerStrikes {
			b.trip(f, ServerCooldown, "")
		}
	}
}

// trip opens the breaker for d. The caller holds the lock.
func (b *Breaker) trip(f *Failure, d time.Duration, note string) {
	b.open, b.probing, b.strikes = true, false, 0
	b.cooldown = d
	b.until = b.now().Add(d)
	slog.Warn("map service paused, using the fallback",
		"service", b.name, "why", f.Kind.String(), "detail", f.Msg,
		"for", d.String(), "note", note)
}

// String helps in test failures.
func (b *Breaker) String() string { return fmt.Sprintf("breaker %s (%s)", b.name, b.State()) }
