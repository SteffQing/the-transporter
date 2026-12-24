package admin

import (
	"context"
	"net/http"
	"slices"

	"github.com/jackc/pgx/v5"

	"github.com/steffqing/the-transporter/backend/internal/activity"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/rules"
)

// rules answers with the rules new bookings are made under now, and every
// version there has been, newest first. Current is null only on a database
// where no version was ever saved (the server saves the first one on start).
func (h *Handler) rules(w http.ResponseWriter, r *http.Request) error {
	history, err := rules.History(r.Context(), h.store.pool)
	if err != nil {
		return err
	}
	var current *rules.Rule
	if len(history) > 0 {
		current = &history[0]
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"current": current, "history": history})
}

// saveRules makes the posted rules the new current version. Bookings that
// already exist keep the version they were made under.
func (h *Handler) saveRules(w http.ResponseWriter, r *http.Request) error {
	var in rules.Rule
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	if err := in.Check(); err != nil {
		return httpx.BadRequest(err.Error())
	}
	saved, err := h.store.saveRules(r.Context(), httpx.Caller(r.Context()).UserID, in)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusCreated, saved)
}

func (s *store) saveRules(ctx context.Context, callerID string, in rules.Rule) (rules.Rule, error) {
	var saved rules.Rule
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		// Checked again in the transaction, from the database, in case the title
		// was taken away a moment ago.
		var title *string
		if err := tx.QueryRow(ctx, `SELECT admin_role FROM users WHERE id = $1 FOR SHARE`, callerID).Scan(&title); err != nil && !db.IsNoRows(err) {
			return err
		}
		if title == nil || *title != httpx.RoleSuperAdmin {
			return httpx.Forbidden("not allowed for your account type")
		}
		cur, err := rules.Current(ctx, tx)
		if err != nil {
			return err
		}
		if cur != nil && cur.CommissionPct == in.CommissionPct && cur.NoShowRefundPct == in.NoShowRefundPct && slices.Equal(cur.LateCancel, in.LateCancel) {
			return httpx.Conflict("these are the rules already")
		}
		if saved, err = rules.Insert(ctx, tx, in, &callerID); err != nil {
			return err
		}
		return activity.Log(ctx, tx, activity.Entry{AdminID: callerID, Action: activity.RulesChanged, Detail: saved.Summary()})
	})
	return saved, err
}
