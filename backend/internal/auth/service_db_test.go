package auth

import (
	"context"
	"errors"
	"net/http"
	"testing"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

type flakyMail struct{ err error }

func (m *flakyMail) Send(context.Context, string, string, string) error { return m.err }

func TestACodeThatWasNeverSentDoesNotMakeThemWait(t *testing.T) {
	m := &flakyMail{err: errors.New("mail server is down")}
	s := NewService(Config{Secret: "test-secret", OTPTTL: 5 * time.Minute, MaxAttempts: 5}, dbtest.New(t), nil, m)
	ctx := context.Background()
	status := func(err error) int {
		var e *httpx.Error
		if errors.As(err, &e) {
			return e.Status
		}
		return 0
	}
	if err := s.RequestOTP(ctx, "pat@example.com"); status(err) != http.StatusServiceUnavailable {
		t.Fatalf("mail down: %v, want a 503", err)
	}
	m.err = nil
	if err := s.RequestOTP(ctx, "pat@example.com"); err != nil {
		t.Fatalf("trying again straight away: %v", err)
	}
	if err := s.RequestOTP(ctx, "pat@example.com"); status(err) != http.StatusTooManyRequests {
		t.Fatalf("a second code within a minute: %v, want a 429", err)
	}
}
