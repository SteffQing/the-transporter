package money

import (
	"context"
	"time"

	"github.com/jackc/pgx/v5"

	"github.com/steffqing/the-transporter/backend/internal/activity"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
)

// Approval says who approves withdrawals: a super admin (Auto false, how it
// starts) or the server, for everything that raises no question.
type Approval struct {
	Auto      bool       `json:"auto"`
	ChangedBy string     `json:"changed_by"` // a name; empty until it is first changed
	ChangedAt *time.Time `json:"changed_at"`
}

// What the server never approves by itself. Both are SQL about a transfer t
// and its owner u, shared by the approval and the admin's list, so what waits
// and the reason shown for it can't disagree.

// tooFast: the trip was completed in under half its planned drive time.
const tooFast = `COALESCE((SELECT tr.completed_at - tr.started_at < make_interval(mins => (SELECT max(ts.minutes_after_start) FROM trip_stops ts WHERE ts.trip_id = tr.id)) / 2
	FROM trips tr WHERE tr.id = t.trip_id), false)`

// personHold: admins (nobody approves their own), and anyone blocked or suspended.
const personHold = `CASE WHEN u.admin_role IS NOT NULL THEN 'admin'
	WHEN EXISTS (SELECT 1 FROM restrictions r WHERE r.user_id = u.id AND r.lifted_at IS NULL) THEN 'restricted' ELSE '' END`

func (s *Service) Approval(ctx context.Context) (Approval, error) {
	var a Approval
	err := s.pool.QueryRow(ctx, `SELECT p.auto_approve, COALESCE(NULLIF(u.full_name, ''), u.email::text, ''), p.changed_at
		FROM payout_settings p LEFT JOIN users u ON u.id = p.changed_by`).Scan(&a.Auto, &a.ChangedBy, &a.ChangedAt)
	return a, err
}

// SetApproval switches between the two. It only reaches withdrawals asked for
// afterwards: what is already waiting still waits for a person.
func (s *Service) SetApproval(ctx context.Context, adminID string, auto bool) error {
	return db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		tag, err := tx.Exec(ctx, `UPDATE payout_settings SET auto_approve = $1, changed_by = $2, changed_at = now() WHERE auto_approve <> $1`, auto, adminID)
		if err != nil || tag.RowsAffected() == 0 {
			return err // already so: nothing to log
		}
		to := "manual"
		if auto {
			to = "auto"
		}
		return activity.Log(ctx, tx, activity.Entry{AdminID: adminID, Action: activity.PayoutApproval, Detail: to})
	})
}

// autoApprove queues the given withdrawals if the server may approve them, and
// returns how many are left for a person. It runs in the transaction that made
// them "requested". The setting is locked, so once switching it off has
// succeeded nothing more is approved.
func (s *Service) autoApprove(ctx context.Context, tx pgx.Tx, userID string, ids []int64) (left int, err error) {
	var auto bool
	if err := tx.QueryRow(ctx, `SELECT auto_approve FROM payout_settings FOR SHARE`).Scan(&auto); err != nil {
		return 0, err
	}
	if !auto {
		return len(ids), nil
	}
	tag, err := tx.Exec(ctx, `UPDATE transfers t SET status = 'queued', approved_at = now(), approved_by = NULL, next_attempt_at = now()
		FROM users u WHERE u.id = t.user_id AND t.user_id = $1 AND t.id = ANY($2) AND t.status = 'requested'
			AND NOT t.sent_back AND `+personHold+` = '' AND NOT `+tooFast, userID, ids)
	return len(ids) - int(tag.RowsAffected()), err
}
