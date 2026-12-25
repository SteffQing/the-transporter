// Package activity is the log of what admins did. Every admin action writes one
// entry in its own transaction, so an action and its entry exist together or
// not at all. The database refuses to change or delete entries (migration 0029).
package activity

import (
	"context"
	"fmt"

	"github.com/jackc/pgx/v5"
)

// The site turns these into words: web/admin/src/pages/Activity.tsx.
const (
	CheckApproved      = "check.approved"
	CheckRejected      = "check.rejected"
	DriverApproved     = "driver.approved"
	DriverSuspended    = "driver.suspended"
	DriverUnsuspended  = "driver.unsuspended"
	PersonBlocked      = "person.blocked"
	PersonUnblocked    = "person.unblocked"
	TripCancelled      = "trip.cancelled"
	BookingCancelled   = "booking.cancelled"
	NoShowRefunded     = "no_show.refunded"
	WithdrawalApproved = "withdrawal.approved"
	WithdrawalSentBack = "withdrawal.sent_back"
	WithdrawalRetried  = "withdrawal.retried"
	PayoutApproval     = "payouts.approval" // detail: auto | manual
	AdminAdded         = "admin.added"
	AdminChanged       = "admin.changed"
	AdminRemoved       = "admin.removed"
	MoneyDownloaded    = "money.downloaded"
	RulesChanged       = "rules.changed"
)

// Entry is one thing an admin did. It can never be removed, so account numbers
// and NINs don't belong in any field.
type Entry struct {
	AdminID    string
	Action     string
	PersonID   string   // who it was done to
	Others     []string // who else it concerns, such as the passengers of a cancelled trip
	TripID     string
	BookingID  string
	AmountKobo int64
	Detail     string
	Reason     string
}

// Log takes a transaction on purpose: it has to be the action's own.
func Log(ctx context.Context, tx pgx.Tx, e Entry) error {
	about := e.Others
	if e.PersonID != "" {
		about = append([]string{e.PersonID}, e.Others...)
	}
	if about == nil {
		about = []string{} // never NULL
	}
	_, err := tx.Exec(ctx, `INSERT INTO activity (admin_id, action, person_id, about, trip_id, booking_id, amount_kobo, detail, reason)
		VALUES ($1, $2, NULLIF($3, '')::uuid, ARRAY(SELECT DISTINCT x::uuid FROM unnest($4::text[]) x),
			NULLIF($5, '')::uuid, NULLIF($6, '')::uuid, NULLIF($7::bigint, 0), $8, $9)`,
		e.AdminID, e.Action, e.PersonID, about, e.TripID, e.BookingID, e.AmountKobo, e.Detail, e.Reason)
	if err != nil {
		return fmt.Errorf("activity log: %w", err)
	}
	return nil
}
