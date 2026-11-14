// Package identity talks to a hosted identity check (NIN + selfie +
// liveness). The person completes it on the provider's page; the result
// comes back by signed webhook. Swapping providers means one new file here.
package identity

import (
	"context"
	"errors"
	"net/http"
	"time"
)

type Link struct {
	ID        string    `json:"-"`
	URL       string    `json:"url"`
	ExpiresAt time.Time `json:"expires_at"`
}

// Result is a finished check. Outcome is one of:
// verified, review, mismatch, not_found, underage, face_mismatch, liveness_failed.
type Result struct {
	EventID        string
	Ref            string // the reference we gave when starting (our check id)
	VerificationID string // the provider's id, to look it up in their dashboard
	Outcome        string
	Score          *float64
	FaceScore      *float64
	Sandbox        bool
}

type Provider interface {
	Name() string
	// StartLink creates a one-time link for this person. ref comes back on the webhook.
	StartLink(ctx context.Context, ref, fullName string) (Link, error)
	// ParseWebhook checks the signature and returns the result. ok=false
	// means a valid event we don't act on (another event type).
	ParseWebhook(r *http.Request) (res Result, ok bool, err error)
}

var ErrBadSignature = errors.New("webhook signature doesn't match")
