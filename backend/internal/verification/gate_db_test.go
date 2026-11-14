package verification

import (
	"context"
	"errors"
	"net/http"
	"testing"

	"github.com/steffqing/the-transporter/backend/internal/consent"
	"github.com/steffqing/the-transporter/backend/internal/platform/dbtest"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

func code(err error) (int, string) {
	var he *httpx.Error
	if errors.As(err, &he) {
		return he.Status, he.Code
	}
	return 0, ""
}

// Passengers book without an identity check; drivers can't publish without theirs.
func TestIdentityCheckIsOptionalForPassengersOnly(t *testing.T) {
	pool := dbtest.New(t)
	ctx := context.Background()
	g := NewGate(pool, consent.NewService(pool))
	user := dbtest.User(t, pool, "Pat Passenger")

	if status, c := code(g.CanBook(ctx, user)); status != http.StatusForbidden || c != "consent_required:"+consent.PrivacyNotice {
		t.Fatalf("booking before accepting the privacy notice: %d %q", status, c)
	}
	if _, err := pool.Exec(ctx, `INSERT INTO consents (user_id, document, version) VALUES ($1, $2, $3)`,
		user, consent.PrivacyNotice, consent.CurrentVersion(consent.PrivacyNotice)); err != nil {
		t.Fatal(err)
	}
	if err := g.CanBook(ctx, user); err != nil {
		t.Fatalf("an unverified passenger who accepted the privacy notice should be able to book, got %v", err)
	}

	// The same person as a driver, with no checks done.
	if status, c := code(g.CanPublish(ctx, user)); status != http.StatusForbidden || c != "driver_required" {
		t.Fatalf("publishing without applying as a driver: %d %q", status, c)
	}
	if _, err := pool.Exec(ctx, `INSERT INTO drivers (user_id, status) VALUES ($1, 'approved')`, user); err != nil {
		t.Fatal(err)
	}
	if status, c := code(g.CanPublish(ctx, user)); status != http.StatusForbidden || c != "verification_required:nin,licence,vehicle" {
		t.Fatalf("publishing with no checks done: %d %q", status, c)
	}
}
