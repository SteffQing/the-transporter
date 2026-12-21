// Package restrict remembers what admins have stopped someone doing, and why:
// a block (no booking, publishing or becoming a driver) or a driver's
// suspension. Lifting one keeps it, so the reason is still there next time.
package restrict

import (
	"context"
	"net/http"
	"strings"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

const (
	Block      = "block"
	Suspension = "suspension"
)

// CheckBlocked returns a 403 the app shows as it is if the person is blocked.
func CheckBlocked(ctx context.Context, q db.DBTX, userID string) error {
	var blocked bool
	if err := q.QueryRow(ctx, `SELECT EXISTS (SELECT 1 FROM restrictions WHERE user_id = $1 AND kind = 'block' AND lifted_at IS NULL)`, userID).Scan(&blocked); err != nil {
		return err
	}
	if blocked {
		return &httpx.Error{Status: http.StatusForbidden, Code: "blocked", Message: "Your account is blocked. Contact support to sort it out"}
	}
	return nil
}

// Add starts a restriction. There is one of each kind at a time.
func Add(ctx context.Context, q db.DBTX, userID, kind, reason, adminID string) error {
	_, err := q.Exec(ctx, `INSERT INTO restrictions (user_id, kind, reason, made_by) VALUES ($1, $2, $3, $4)`, userID, kind, reason, adminID)
	if db.IsUniqueViolation(err) {
		return httpx.Conflict("that was already done. Reload the page")
	}
	return err
}

// Lift ends a restriction and says whether there was one.
func Lift(ctx context.Context, q db.DBTX, userID, kind, adminID string) (bool, error) {
	tag, err := q.Exec(ctx, `UPDATE restrictions SET lifted_at = now(), lifted_by = $3 WHERE user_id = $1 AND kind = $2 AND lifted_at IS NULL`, userID, kind, adminID)
	return tag.RowsAffected() > 0, err
}

// DecodeReason reads the required {reason} of a request.
func DecodeReason(r *http.Request) (string, error) {
	var in struct {
		Reason string `json:"reason"`
	}
	if r.ContentLength != 0 {
		if err := httpx.Decode(r, &in); err != nil {
			return "", err
		}
	}
	in.Reason = strings.TrimSpace(in.Reason)
	if in.Reason == "" || len([]rune(in.Reason)) > 300 {
		return "", httpx.BadRequest("say why in at most 300 characters")
	}
	return in.Reason, nil
}
