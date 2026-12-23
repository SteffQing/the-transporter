// Package rules keeps the commission and refund rules as versions in the
// database (fare_rules, migration 0030). A version is never changed: saving new
// rules adds one, and each booking remembers the version it was made under, so
// a change only reaches bookings made after it.
package rules

import (
	"context"
	"encoding/json"
	"fmt"
	"strings"
	"sync"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/pricing"
)

// Step: cancel less than WithinMinutes before pickup, get RefundPct back.
type Step struct {
	WithinMinutes int   `json:"within_minutes"`
	RefundPct     int64 `json:"refund_pct"`
}

// Rule is one version of the rules.
type Rule struct {
	ID              int64     `json:"id"`
	CommissionPct   int64     `json:"commission_pct"`
	NoShowRefundPct int64     `json:"no_show_refund_pct"`
	LateCancel      []Step    `json:"late_cancel"` // shortest notice first
	CreatedBy       *string   `json:"created_by"`  // nil for the first one, from .env
	CreatedByName   string    `json:"created_by_name"`
	CreatedAt       time.Time `json:"created_at"`
}

// FromRates is the rule an old .env would have described.
func FromRates(r pricing.Rates) Rule {
	out := Rule{CommissionPct: r.CommissionPct, NoShowRefundPct: r.NoShowRefundPct, LateCancel: []Step{}}
	for _, st := range r.LateCancel {
		out.LateCancel = append(out.LateCancel, Step{int(st.Within / time.Minute), st.RefundPct})
	}
	return out
}

// Rates is this rule applied to base: base's price guardrail stays.
func (r Rule) Rates(base pricing.Rates) pricing.Rates {
	base.CommissionPct, base.NoShowRefundPct = r.CommissionPct, r.NoShowRefundPct
	base.LateCancel = r.steps()
	return base
}

func (r Rule) steps() []pricing.CancelStep {
	out := make([]pricing.CancelStep, len(r.LateCancel))
	for i, st := range r.LateCancel {
		out[i] = pricing.CancelStep{Within: time.Duration(st.WithinMinutes) * time.Minute, RefundPct: st.RefundPct}
	}
	return out
}

// Check validates a rule typed in by an admin and puts its late-cancel steps in
// order. The error is plain English, meant to be shown.
func (r *Rule) Check() error {
	steps, err := pricing.CheckRates(r.CommissionPct, r.NoShowRefundPct, r.steps())
	if err != nil {
		return err
	}
	r.LateCancel = FromRates(pricing.Rates{LateCancel: steps}).LateCancel
	return nil
}

// Summary says the rule in a line, for the activity log.
func (r Rule) Summary() string {
	parts := []string{
		fmt.Sprintf("commission %d%%", r.CommissionPct),
		fmt.Sprintf("no-show gets %d%% back", r.NoShowRefundPct),
	}
	if len(r.LateCancel) == 0 {
		parts = append(parts, "cancelling always gets everything back")
	}
	for _, st := range r.LateCancel {
		parts = append(parts, fmt.Sprintf("cancel under %s gets %d%% back", Within(st.WithinMinutes), st.RefundPct))
	}
	return strings.Join(parts, ", ")
}

// Within says a time before pickup: "24 hours", "90 minutes".
func Within(minutes int) string {
	switch {
	case minutes%60 == 0 && minutes/60 == 1:
		return "1 hour"
	case minutes%60 == 0:
		return fmt.Sprintf("%d hours", minutes/60)
	default:
		return fmt.Sprintf("%d minutes", minutes)
	}
}

const cols = `r.id, r.commission_pct, r.no_show_refund_pct, r.late_cancel, r.created_by::text,
	COALESCE(NULLIF(u.full_name, ''), u.email::text, ''), r.created_at`

const from = ` FROM fare_rules r LEFT JOIN users u ON u.id = r.created_by`

func scan(row pgx.Row) (Rule, error) {
	var r Rule
	var steps []byte
	if err := row.Scan(&r.ID, &r.CommissionPct, &r.NoShowRefundPct, &steps, &r.CreatedBy, &r.CreatedByName, &r.CreatedAt); err != nil {
		return r, err
	}
	r.LateCancel = []Step{}
	return r, json.Unmarshal(steps, &r.LateCancel)
}

// Current is the newest version, or nil when none has been saved yet.
func Current(ctx context.Context, q db.DBTX) (*Rule, error) {
	r, err := scan(q.QueryRow(ctx, `SELECT `+cols+from+` ORDER BY r.id DESC LIMIT 1`))
	if db.IsNoRows(err) {
		return nil, nil
	}
	return &r, err
}

// History is every version, newest first.
func History(ctx context.Context, q db.DBTX) ([]Rule, error) {
	rows, err := q.Query(ctx, `SELECT `+cols+from+` ORDER BY r.id DESC`)
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (Rule, error) { return scan(row) })
}

// Insert saves r (already checked) as the new current version. by is the admin
// who saved it. Do it in the same transaction as the activity log entry.
func Insert(ctx context.Context, tx pgx.Tx, r Rule, by *string) (Rule, error) {
	steps, err := json.Marshal(r.LateCancel)
	if err != nil {
		return r, err
	}
	var id int64
	err = tx.QueryRow(ctx, `INSERT INTO fare_rules (commission_pct, no_show_refund_pct, late_cancel, created_by)
		VALUES ($1, $2, $3, $4::uuid) RETURNING id`, r.CommissionPct, r.NoShowRefundPct, steps, by).Scan(&id)
	if err != nil {
		return r, err
	}
	return scan(tx.QueryRow(ctx, `SELECT `+cols+from+` WHERE r.id = $1`, id))
}

// Seed makes the first version from the old .env values when there is none
// yet, and gives every booking that has no version that one: until someone
// saves new rules, nothing changes. It is safe to run on every start, also from
// two servers at once.
func Seed(ctx context.Context, pool *pgxpool.Pool, env pricing.Rates) error {
	return db.InTx(ctx, pool, func(tx pgx.Tx) error {
		if _, err := tx.Exec(ctx, `SELECT pg_advisory_xact_lock(30)`); err != nil {
			return err
		}
		var seeded bool
		if err := tx.QueryRow(ctx, `SELECT EXISTS (SELECT 1 FROM fare_rules)`).Scan(&seeded); err != nil || seeded {
			return err
		}
		first, err := Insert(ctx, tx, FromRates(env), nil)
		if err != nil {
			return err
		}
		_, err = tx.Exec(ctx, `UPDATE bookings SET rules_id = $1 WHERE rules_id IS NULL`, first.ID)
		return err
	})
}

// Cache remembers versions by id. They never change, so it never goes stale.
type Cache struct {
	mu   sync.Mutex
	byID map[int64]Rule
}

func NewCache() *Cache { return &Cache{byID: map[int64]Rule{}} }

// Get returns one version.
func (c *Cache) Get(ctx context.Context, q db.DBTX, id int64) (Rule, error) {
	c.mu.Lock()
	r, ok := c.byID[id]
	c.mu.Unlock()
	if ok {
		return r, nil
	}
	r, err := scan(q.QueryRow(ctx, `SELECT `+cols+from+` WHERE r.id = $1`, id))
	if err != nil {
		return r, err
	}
	c.mu.Lock()
	c.byID[id] = r
	c.mu.Unlock()
	return r, nil
}
