package verification

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"log/slog"
	"net/http"
	"strconv"
	"strings"

	"github.com/jackc/pgx/v5"

	"github.com/steffqing/the-transporter/backend/internal/consent"
	"github.com/steffqing/the-transporter/backend/internal/identity"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// Hosted NIN check (IDENTITY_PROVIDER=ninja):
//   1. app calls StartNIN, gets a one-time link, opens it in a browser tab
//   2. the person enters their NIN, takes a selfie and a liveness check there
//   3. the provider's webhook lands in HandleWebhook: verified approves the
//      check, review sends it to the admin queue, anything else rejects it
//      with a reason the person can act on
// We never see or store the NIN or the selfie in this mode.

// What the person is told when a hosted check fails.
var hostedReasons = map[string]string{
	"mismatch":        "The name on your NIN record doesn't match your name here. Fix your name in your profile, then try again.",
	"not_found":       "We couldn't find that NIN. Check the number and try again.",
	"underage":        "You must be 18 or older to use Transporter.",
	"face_mismatch":   "Your selfie didn't match the photo on your NIN record. Try again in good light, without glasses or a cap.",
	"liveness_failed": "The liveness check didn't pass. Try again in good light, facing the camera.",
}

func (s *Service) HostedEnabled() bool { return s.hosted != nil }

// StartNIN creates a check and the link to complete it. Starting again
// abandons any earlier unfinished link.
func (s *Service) StartNIN(ctx context.Context, userID string) (identity.Link, error) {
	if s.hosted == nil {
		return identity.Link{}, &httpx.Error{Status: http.StatusConflict, Code: "use_upload",
			Message: "identity checks are reviewed by hand: upload your NIN slip and a selfie"}
	}
	for _, doc := range []string{consent.PrivacyNotice, consent.IdentityCheck} {
		if err := s.consents.Require(ctx, userID, doc); err != nil {
			return identity.Link{}, err
		}
	}
	var name string
	var verified bool
	if err := s.pool.QueryRow(ctx, `SELECT full_name, id_verified_at IS NOT NULL FROM users WHERE id = $1`, userID).Scan(&name, &verified); err != nil {
		return identity.Link{}, err
	}
	if verified {
		return identity.Link{}, httpx.Conflict("your identity is already verified")
	}
	if len(strings.Fields(name)) < 2 {
		return identity.Link{}, httpx.BadRequest("add your full name (as on your NIN) first")
	}
	var id int64
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		if _, err := tx.Exec(ctx, `UPDATE checks SET status = 'abandoned' WHERE user_id = $1 AND kind = 'nin' AND status = 'started'`, userID); err != nil {
			return err
		}
		return tx.QueryRow(ctx, `INSERT INTO checks (user_id, kind, status, provider) VALUES ($1, 'nin', 'started', $2) RETURNING id`,
			userID, s.hosted.Name()).Scan(&id)
	})
	if err != nil {
		return identity.Link{}, err
	}
	link, err := s.hosted.StartLink(ctx, fmt.Sprintf("check:%d", id), name)
	if err != nil {
		_, _ = s.pool.Exec(ctx, `UPDATE checks SET status = 'abandoned' WHERE id = $1`, id)
		return identity.Link{}, err
	}
	return link, nil
}

func (s *Service) HandleWebhook(r *http.Request) error {
	if s.hosted == nil {
		return httpx.NotFound("no identity provider configured")
	}
	res, ok, err := s.hosted.ParseWebhook(r)
	if errors.Is(err, identity.ErrBadSignature) {
		return &httpx.Error{Status: http.StatusUnauthorized, Code: "unauthorized", Message: err.Error()}
	}
	if err != nil {
		return httpx.BadRequest("invalid webhook")
	}
	if !ok {
		return nil
	}
	if res.Sandbox && s.prod {
		slog.Warn("ignoring sandbox identity webhook in production", "ref", res.Ref)
		return nil
	}
	ctx := r.Context()
	tag, err := s.pool.Exec(ctx, `INSERT INTO webhook_events (provider, event_id) VALUES ($1, $2) ON CONFLICT DO NOTHING`, s.hosted.Name(), res.EventID)
	if err != nil {
		return err
	}
	if tag.RowsAffected() == 0 {
		return nil // already handled
	}
	id, err := strconv.ParseInt(strings.TrimPrefix(res.Ref, "check:"), 10, 64)
	if err != nil {
		slog.Warn("identity webhook for unknown reference", "ref", res.Ref)
		return nil
	}
	details := map[string]string{"provider": s.hosted.Name(), "verification_id": res.VerificationID, "outcome": res.Outcome}
	if res.FaceScore != nil {
		details["face_score"] = strconv.FormatFloat(*res.FaceScore, 'f', 0, 64)
	}
	if res.Score != nil {
		details["score"] = strconv.FormatFloat(*res.Score, 'f', 0, 64)
	}
	dj, _ := json.Marshal(details)
	// An abandoned link that still got completed counts: it's the same person.
	tag, err = s.pool.Exec(ctx, `UPDATE checks SET status = 'submitted', details = $2, submitted_at = now()
		WHERE id = $1 AND kind = 'nin' AND status IN ('started', 'abandoned')`, id, dj)
	if err != nil || tag.RowsAffected() == 0 {
		return err
	}
	switch res.Outcome {
	case "verified":
		return s.Decide(ctx, "", id, true, "")
	case "review":
		s.waiting()
		return nil // stays in the admin queue; the selfie is in the provider's dashboard for 7 days
	default:
		reason, known := hostedReasons[res.Outcome]
		if !known {
			reason = "We couldn't verify your identity. Please try again."
		}
		return s.Decide(ctx, "", id, false, reason)
	}
}
