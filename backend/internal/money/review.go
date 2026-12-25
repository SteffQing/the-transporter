package money

import (
	"context"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"

	"github.com/steffqing/the-transporter/backend/internal/activity"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// Withdrawal is everything one person has asked for, with what an admin needs
// to judge it: where it goes and what each part of it is for.
type Withdrawal struct {
	UserID           string           `json:"user_id"`
	FullName         string           `json:"full_name"`
	Email            string           `json:"email"`
	Phone            *string          `json:"phone"`
	BankName         *string          `json:"bank_name"`
	AccountName      *string          `json:"account_name"`
	Last4            *string          `json:"last4"`
	AccountNumber    *string          `json:"account_number"`     // in full, for super admins only (see Handler.withdrawals)
	AccountUpdatedAt *time.Time       `json:"account_updated_at"` // send back when approving
	TotalKobo        int64            `json:"total_kobo"`
	RequestedAt      time.Time        `json:"requested_at"` // the oldest part
	// Why the server won't approve anything of theirs by itself: "admin",
	// "restricted" (blocked or suspended) or "".
	Hold  string           `json:"hold"`
	Items []WithdrawalItem `json:"items"`
}

type WithdrawalItem struct {
	ID            int64   `json:"id"`
	Kind          string  `json:"kind"` // refund | payout
	AmountKobo    int64   `json:"amount_kobo"`
	Route         *string `json:"route"`
	FareKobo      *int64  `json:"fare_kobo"` // the booking's fare, or everything the trip earned
	BookingStatus *string `json:"booking_status"`
	Reason        *string `json:"reason"` // why the booking ended
	// A payout's trip: how long the drive should take and how long it was on the
	// road. TooFast means under half of it, so the driver may have pressed
	// Complete without driving.
	PlannedMin *int `json:"planned_min"`
	TookMin    *int `json:"took_min"`
	TooFast    bool `json:"too_fast"`
	SentBack   bool `json:"sent_back"` // an admin sent it back before
}

// Withdrawals lists what is waiting for an admin, longest wait first.
func (s *Service) Withdrawals(ctx context.Context) ([]Withdrawal, error) {
	rows, err := s.pool.Query(ctx, `
		SELECT t.user_id, u.full_name, u.email, u.phone, ba.bank_name, ba.account_name, ba.last4, ba.account_number, ba.updated_at,
			COALESCE(t.requested_at, t.created_at), t.id, t.kind, t.amount_kobo,
			CASE WHEN t.booking_id IS NOT NULL THEN b.board_name || ' to ' || b.alight_name
			     ELSE (SELECT string_agg(ts.name, ' to ' ORDER BY ts.seq) FROM trip_stops ts WHERE ts.trip_id = t.trip_id) END,
			COALESCE(b.amount_kobo, (SELECT SUM(CASE x.status WHEN 'completed' THEN x.amount_kobo WHEN 'no_show' THEN x.no_show_fee_kobo
				ELSE x.cancel_fee_kobo END) FROM bookings x WHERE x.trip_id = t.trip_id))::bigint,
			b.status, b.cancel_reason, `+personHold+`,
			(SELECT max(ts.minutes_after_start) FROM trip_stops ts WHERE ts.trip_id = t.trip_id),
			(SELECT round(EXTRACT(EPOCH FROM tr.completed_at - tr.started_at) / 60)::int FROM trips tr WHERE tr.id = t.trip_id),
			`+tooFast+`, t.sent_back
		FROM transfers t
		JOIN users u ON u.id = t.user_id
		LEFT JOIN bookings b ON b.id = t.booking_id
		LEFT JOIN bank_accounts ba ON ba.user_id = t.user_id
		WHERE t.status = 'requested'
		ORDER BY 10, t.id LIMIT 500`)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []Withdrawal{}
	at := map[string]int{}
	for rows.Next() {
		var w Withdrawal
		var i WithdrawalItem
		if err := rows.Scan(&w.UserID, &w.FullName, &w.Email, &w.Phone, &w.BankName, &w.AccountName, &w.Last4, &w.AccountNumber, &w.AccountUpdatedAt,
			&w.RequestedAt, &i.ID, &i.Kind, &i.AmountKobo, &i.Route, &i.FareKobo, &i.BookingStatus, &i.Reason, &w.Hold,
			&i.PlannedMin, &i.TookMin, &i.TooFast, &i.SentBack); err != nil {
			return nil, err
		}
		n, seen := at[w.UserID]
		if !seen {
			n = len(out)
			at[w.UserID] = n
			out = append(out, w)
		}
		out[n].Items = append(out[n].Items, i)
		out[n].TotalKobo += i.AmountKobo
	}
	return out, rows.Err()
}

var errWithdrawalChanged = &httpx.Error{Status: 409, Code: "withdrawal_changed", Message: "this withdrawal changed since you opened it; look at it again"}

// Approve queues exactly the transfers the admin looked at, for exactly the
// account they saw. If either changed, nothing is approved.
func (s *Service) Approve(ctx context.Context, adminID, userID string, ids []int64, account time.Time) error {
	if len(ids) == 0 {
		return httpx.BadRequest("nothing to approve")
	}
	if adminID == userID {
		return httpx.Conflict("someone else has to approve your own withdrawal")
	}
	return db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		// Locked, so the person can't change the account while it is being approved.
		var updated time.Time
		err := tx.QueryRow(ctx, `SELECT updated_at FROM bank_accounts WHERE user_id = $1 FOR UPDATE`, userID).Scan(&updated)
		if db.IsNoRows(err) {
			return errWithdrawalChanged
		}
		if err != nil {
			return err
		}
		if !updated.Equal(account) {
			return errWithdrawalChanged
		}
		var moved int
		var total int64
		if err := tx.QueryRow(ctx, `WITH going AS (
				UPDATE transfers SET status = 'queued', approved_at = now(), approved_by = $1, next_attempt_at = now()
				WHERE user_id = $2 AND id = ANY($3) AND status = 'requested' RETURNING amount_kobo)
			SELECT count(*)::int, COALESCE(SUM(amount_kobo), 0)::bigint FROM going`, adminID, userID, ids).Scan(&moved, &total); err != nil {
			return err
		}
		if moved != len(ids) {
			return errWithdrawalChanged
		}
		return activity.Log(ctx, tx, activity.Entry{AdminID: adminID, Action: activity.WithdrawalApproved, PersonID: userID, AmountKobo: total})
	})
}

// SendBack returns a withdrawal to the person with the reason. The money is
// still theirs: they can put it right and ask again.
func (s *Service) SendBack(ctx context.Context, adminID, userID string, ids []int64, note string) error {
	note = strings.TrimSpace(note)
	if note == "" || len(note) > 300 {
		return httpx.BadRequest("say why in at most 300 characters; they will see it")
	}
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		var moved int
		var total int64
		if err := tx.QueryRow(ctx, `WITH back AS (
				UPDATE transfers SET status = 'ready', review_note = $3, sent_back = true
				WHERE user_id = $1 AND id = ANY($2) AND status = 'requested' RETURNING amount_kobo)
			SELECT count(*)::int, COALESCE(SUM(amount_kobo), 0)::bigint FROM back`, userID, ids, note).Scan(&moved, &total); err != nil {
			return err
		}
		if len(ids) == 0 || moved != len(ids) {
			return errWithdrawalChanged
		}
		return activity.Log(ctx, tx, activity.Entry{AdminID: adminID, Action: activity.WithdrawalSentBack, PersonID: userID, AmountKobo: total, Reason: note})
	})
	if err == nil {
		s.tell(userID, "withdrawal.sent_back")
	}
	return err
}
