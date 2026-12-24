package breaker

import (
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strconv"
	"strings"
	"time"
)

// FromHTTP turns a Google reply that is not 200 into an error: a *Failure when
// it says Google is down, otherwise an error wrapping ErrNotDown. It reads a
// little of the body for Google's own status and message. A 200 returns nil.
func FromHTTP(service string, resp *http.Response) error {
	if resp.StatusCode == http.StatusOK {
		return nil
	}
	raw, _ := io.ReadAll(io.LimitReader(resp.Body, 8<<10))
	var body struct {
		Error struct {
			Status  string `json:"status"`
			Message string `json:"message"`
		} `json:"error"`
	}
	_ = json.Unmarshal(raw, &body)
	return FromStatus(service, resp.StatusCode, body.Error.Status, body.Error.Message,
		ParseRetryAfter(resp.Header.Get("Retry-After"), time.Now()))
}

// FromStatus classifies one Google answer. code is the HTTP code (200 for the
// old APIs that put the result in the body), status and message are Google's
// own words. It returns nil when status is a good answer: "", "OK" or
// "ZERO_RESULTS" with a 200.
func FromStatus(service string, code int, status, message string, retry time.Duration) error {
	st := strings.ToUpper(strings.TrimSpace(status))
	low := strings.ToLower(message)
	if code == http.StatusOK && (st == "" || st == "OK" || st == "ZERO_RESULTS") {
		return nil
	}
	msg := fmt.Sprintf("%s: status %d", service, code)
	if st != "" {
		msg += " " + st
	}
	if m := strings.TrimSpace(message); m != "" {
		if len(m) > 160 {
			m = m[:160]
		}
		msg += ": " + m
	}
	kind := Kind(0)
	switch {
	case code == http.StatusTooManyRequests || st == "OVER_QUERY_LIMIT" || st == "RESOURCE_EXHAUSTED":
		kind = KindRateLimit
	case strings.Contains(low, "billing") || st == "BILLING_DISABLED":
		kind = KindDenied
	case strings.Contains(low, "quota"):
		kind = KindRateLimit
	case code == http.StatusForbidden || code == http.StatusUnauthorized ||
		st == "REQUEST_DENIED" || st == "PERMISSION_DENIED" || st == "UNAUTHENTICATED" || st == "API_KEY_INVALID" ||
		strings.Contains(low, "api key not valid"):
		kind = KindDenied
	case code >= 500 || st == "UNKNOWN_ERROR" || st == "UNAVAILABLE" || st == "INTERNAL" || st == "DEADLINE_EXCEEDED":
		kind = KindServer
	}
	if kind == 0 {
		return fmt.Errorf("%w: %s", ErrNotDown, msg)
	}
	f := &Failure{Kind: kind, Msg: msg}
	if kind == KindRateLimit {
		f.RetryAfter = retry
	}
	return f
}

// ParseRetryAfter reads a Retry-After header: seconds or an HTTP date. It
// returns 0 when the header is missing or makes no sense.
func ParseRetryAfter(v string, now time.Time) time.Duration {
	v = strings.TrimSpace(v)
	if v == "" {
		return 0
	}
	if secs, err := strconv.Atoi(v); err == nil && secs > 0 {
		return time.Duration(secs) * time.Second
	}
	if t, err := http.ParseTime(v); err == nil && t.After(now) {
		return t.Sub(now)
	}
	return 0
}

// NoKey is the failure for a Google call with no API key set.
func NoKey(service string) error {
	return &Failure{Kind: KindDenied, Msg: service + ": no API key is set"}
}
