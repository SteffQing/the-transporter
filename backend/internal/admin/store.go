package admin

import (
	"context"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/money"
	"github.com/steffqing/the-transporter/backend/internal/platform/listing"
)

// Reporting queries for the admin dashboard.
type store struct{ pool *pgxpool.Pool }

type Money struct {
	GrossTodayKobo     int64 `json:"gross_today_kobo"` // fares from completed bookings, plus no-show fees
	Gross7dKobo        int64 `json:"gross_7d_kobo"`
	Gross30dKobo       int64 `json:"gross_30d_kobo"`
	Commission7dKobo   int64 `json:"commission_7d_kobo"`
	Commission30dKobo  int64 `json:"commission_30d_kobo"`
	CollectedTodayKobo int64 `json:"collected_today_kobo"` // booking payments that arrived today
	HeldKobo           int64 `json:"held_kobo"`            // paid for trips that haven't happened yet
	AwaitingKobo       int64 `json:"awaiting_kobo"`        // approved, passenger hasn't paid yet
	PayoutsDueKobo     int64 `json:"payouts_due_kobo"`     // owed to drivers, not yet sent
	RefundsDueKobo     int64 `json:"refunds_due_kobo"`     // owed to passengers, not yet sent
	WithdrawalsWaiting int   `json:"withdrawals_waiting"`  // people whose withdrawal needs an admin to approve it
	TransfersStuck     int   `json:"transfers_stuck"`      // out of automatic retries, needs an admin retry
	TransfersUnclear   int   `json:"transfers_unclear"`    // the bank has given no final answer for a day
}

// Backup is when the nightly backup last succeeded (nil: never).
type Backup struct {
	LastAt *time.Time `json:"last_at"`
}

func (s *store) backup(ctx context.Context) (Backup, error) {
	var b Backup
	err := s.pool.QueryRow(ctx, `SELECT max(finished_at) FROM backup_runs`).Scan(&b.LastAt)
	return b, err
}

type People struct {
	Riders          int `json:"riders"`
	NewRiders7d     int `json:"new_riders_7d"`
	Verified        int `json:"verified"` // people with a verified identity
	DriversApproved int `json:"drivers_approved"`
	DriversPending  int `json:"drivers_pending"`
	ChecksWaiting   int `json:"checks_waiting"`
}

type Trips struct {
	DepartingToday  int `json:"departing_today"`
	Upcoming        int `json:"upcoming"`    // published, not yet departed
	OnTheRoad       int `json:"on_the_road"` // in progress
	RequestsWaiting int `json:"requests_waiting"`
	Completed7d     int `json:"completed_7d"`
	Cancelled7d     int `json:"cancelled_7d"`
	SeatsReleased7d int `json:"seats_released_7d"` // approved but not paid in time
}

type Day struct {
	Day       time.Time `json:"day"`
	GrossKobo int64     `json:"gross_kobo"`
	Trips     int       `json:"trips"`
}

// Movement is money in (a booking payment) or out (a refund or payout).
type Movement struct {
	ID         string    `json:"id"` // "pay-12" or "tx-7"
	TransferID *int64    `json:"transfer_id"`
	UserID     string    `json:"user_id"`
	Kind       string    `json:"kind"` // payment | refund | payout
	Email      string    `json:"email"`
	FullName   string    `json:"full_name"`
	AmountKobo int64     `json:"amount_kobo"`
	Status     string    `json:"status"` // payment: paid | part_paid | closed. transfer: ready | requested | queued | pending | sent | failed | needs_account
	Error      *string   `json:"error"`
	At         time.Time `json:"at"`
}

type UserRow struct {
	ID           string    `json:"id"`
	Email        string    `json:"email"`
	FullName     string    `json:"full_name"`
	Phone        *string   `json:"phone"`
	Role         string    `json:"role"`
	DriverStatus *string   `json:"driver_status"`
	Trips        int       `json:"trips"`
	Verified     bool      `json:"verified"`
	BankOnFile   bool      `json:"bank_on_file"`
	Blocked      bool      `json:"blocked"`
	CreatedAt    time.Time `json:"created_at"`
}

// Lagos time: "today" means a Nigerian day, not a UTC one.
const today = `(now() AT TIME ZONE 'Africa/Lagos')::date`

func (s *store) money(ctx context.Context, commissionPct int64) (Money, error) {
	var m Money
	err := s.pool.QueryRow(ctx, `
		SELECT
			COALESCE(SUM(earned) FILTER (WHERE status IN ('completed', 'no_show') AND (ended_at AT TIME ZONE 'Africa/Lagos')::date = `+today+`), 0),
			COALESCE(SUM(earned) FILTER (WHERE status IN ('completed', 'no_show') AND ended_at > now() - interval '7 days'), 0),
			COALESCE(SUM(earned) FILTER (WHERE status IN ('completed', 'no_show') AND ended_at > now() - interval '30 days'), 0),
			COALESCE(SUM(amount_kobo) FILTER (WHERE status = 'confirmed'), 0),
			-- Our cut: each booking at the commission of the rules it was made under.
			COALESCE(SUM(earned * pct / 100) FILTER (WHERE status IN ('completed', 'no_show') AND ended_at > now() - interval '7 days'), 0),
			COALESCE(SUM(earned * pct / 100) FILTER (WHERE status IN ('completed', 'no_show') AND ended_at > now() - interval '30 days'), 0)
		FROM (SELECT b.status, b.ended_at, b.amount_kobo,
				CASE WHEN b.status = 'no_show' THEN b.no_show_fee_kobo ELSE b.amount_kobo END AS earned,
				COALESCE(r.commission_pct, $1) AS pct
			FROM bookings b LEFT JOIN fare_rules r ON r.id = b.rules_id
			UNION ALL -- late-cancellation fees count once the trip has run
			SELECT 'completed', t.completed_at, b.cancel_fee_kobo, b.cancel_fee_kobo, COALESCE(r.commission_pct, $1)
			FROM bookings b JOIN trips t ON t.id = b.trip_id LEFT JOIN fare_rules r ON r.id = b.rules_id
			WHERE b.cancel_fee_kobo > 0 AND t.status = 'completed') bookings`, commissionPct).Scan(&m.GrossTodayKobo, &m.Gross7dKobo, &m.Gross30dKobo, &m.HeldKobo, &m.Commission7dKobo, &m.Commission30dKobo)
	if err != nil {
		return m, err
	}
	err = s.pool.QueryRow(ctx, `
		SELECT
			(SELECT COALESCE(SUM(received_kobo), 0) FROM payments
				WHERE status = 'paid' AND (paid_at AT TIME ZONE 'Africa/Lagos')::date = `+today+`),
			(SELECT COALESCE(SUM(amount_kobo), 0) FROM bookings WHERE status = 'approved'),
			COALESCE(SUM(amount_kobo) FILTER (WHERE kind = 'payout' AND status <> 'sent'), 0),
			COALESCE(SUM(amount_kobo) FILTER (WHERE kind = 'refund' AND status <> 'sent'), 0),
			count(DISTINCT user_id) FILTER (WHERE status = 'requested'),
			count(*) FILTER (WHERE status = 'failed' AND attempts >= $1),
			count(*) FILTER (WHERE status = 'pending' AND pending_at < now() - interval '1 day')
		FROM transfers`, money.MaxAttempts).Scan(&m.CollectedTodayKobo, &m.AwaitingKobo, &m.PayoutsDueKobo, &m.RefundsDueKobo, &m.WithdrawalsWaiting, &m.TransfersStuck, &m.TransfersUnclear)
	return m, err
}

func (s *store) people(ctx context.Context) (People, error) {
	var p People
	err := s.pool.QueryRow(ctx, `
		SELECT
			(SELECT count(*) FROM users WHERE role = 'rider' AND admin_role IS NULL),
			(SELECT count(*) FROM users WHERE role = 'rider' AND admin_role IS NULL AND created_at > now() - interval '7 days'),
			(SELECT count(*) FROM users WHERE id_verified_at IS NOT NULL),
			(SELECT count(*) FROM drivers WHERE status = 'approved'),
			(SELECT count(*) FROM drivers WHERE status = 'pending'),
			(SELECT count(*) FROM checks WHERE status = 'submitted')`).
		Scan(&p.Riders, &p.NewRiders7d, &p.Verified, &p.DriversApproved, &p.DriversPending, &p.ChecksWaiting)
	return p, err
}

func (s *store) trips(ctx context.Context) (Trips, error) {
	var t Trips
	err := s.pool.QueryRow(ctx, `
		SELECT
			(SELECT count(*) FROM trips WHERE status IN ('published', 'in_progress', 'completed')
				AND (departure_at AT TIME ZONE 'Africa/Lagos')::date = `+today+`),
			(SELECT count(*) FROM trips WHERE status = 'published' AND departure_at > now()),
			(SELECT count(*) FROM trips WHERE status = 'in_progress'),
			(SELECT count(*) FROM bookings WHERE status = 'pending'),
			(SELECT count(*) FROM trips WHERE status = 'completed' AND completed_at > now() - interval '7 days'),
			(SELECT count(*) FROM trips WHERE status = 'cancelled' AND cancelled_at > now() - interval '7 days'),
			(SELECT COALESCE(SUM(seats), 0) FROM bookings WHERE status = 'released' AND ended_at > now() - interval '7 days')`).
		Scan(&t.DepartingToday, &t.Upcoming, &t.OnTheRoad, &t.RequestsWaiting, &t.Completed7d, &t.Cancelled7d, &t.SeatsReleased7d)
	return t, err
}

// daily returns the last n days (Lagos time), oldest first, with zero days filled in.
func (s *store) daily(ctx context.Context, n int) ([]Day, error) {
	rows, err := s.pool.Query(ctx, `
		SELECT d::date, COALESCE(SUM(CASE WHEN b.status = 'no_show' THEN b.no_show_fee_kobo ELSE b.amount_kobo END), 0), count(DISTINCT b.trip_id)
		FROM generate_series(`+today+` - ($1::int - 1), `+today+`, interval '1 day') d
		LEFT JOIN bookings b ON b.status IN ('completed', 'no_show')
			AND (b.ended_at AT TIME ZONE 'Africa/Lagos')::date = d::date
		GROUP BY d ORDER BY d`, n)
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (Day, error) {
		var d Day
		err := row.Scan(&d.Day, &d.GrossKobo, &d.Trips)
		return d, err
	})
}

// moneyMoves is every naira in and out, as rows m. A part payment the bank only
// reported as a total has no receipt, so its date falls back to when it was opened.
const moneyMoves = `(
			SELECT 'pay-' || p.id AS id, NULL::bigint AS transfer_id, u.id AS user_id, 'payment' AS kind, u.email::text AS email, u.full_name, u.phone, p.received_kobo AS amount_kobo,
				CASE p.status WHEN 'awaiting' THEN 'part_paid' ELSE p.status END AS status, NULL::text AS error,
				COALESCE(p.paid_at, p.closed_at, (SELECT max(received_at) FROM payment_receipts r WHERE r.payment_id = p.id), p.created_at) AS at
			FROM payments p JOIN bookings b ON b.id = p.booking_id JOIN users u ON u.id = b.passenger_id
			WHERE p.received_kobo > 0
			UNION ALL
			SELECT 'tx-' || t.id, t.id, u.id, t.kind, u.email::text, u.full_name, u.phone, t.amount_kobo, t.status, t.last_error, COALESCE(t.sent_at, t.created_at)
			FROM transfers t JOIN users u ON u.id = t.user_id
		) m`

const moveCols = `m.id, m.transfer_id, m.user_id::text, m.kind, m.email, m.full_name, m.amount_kobo, m.status, m.error, m.at`

// movements lists money in and out, latest first: everyone's, one person's, or
// that of people matching a search.
func (s *store) movements(ctx context.Context, userID, q string, after listing.Cursor, limit int) ([]Movement, error) {
	return list[Movement](ctx, s.pool, `SELECT `+moveCols+` FROM `+moneyMoves+`
		WHERE ($1 = '' OR m.user_id = NULLIF($1, '')::uuid)
			AND ($2 = '' OR m.full_name ILIKE '%' || $2 || '%' OR m.email ILIKE '%' || $2 || '%' OR ($3 <> '' AND m.phone LIKE $3))
			AND ($4::timestamptz IS NULL OR (m.at, m.id) < ($4, $5))
		ORDER BY m.at DESC, m.id DESC LIMIT $6`, userID, listing.Escape(q), listing.Phone(q), after.Time(), after.ID, limit)
}

// users is one page of people, newest first.
func (s *store) users(ctx context.Context, q listing.Query) ([]UserRow, *string, error) {
	rows, err := s.pool.Query(ctx, `
		SELECT u.id, u.email, u.full_name, u.phone, COALESCE(u.admin_role, u.role), d.status,
			(SELECT count(*) FROM bookings b WHERE b.passenger_id = u.id AND b.status = 'completed')
				+ (SELECT count(*) FROM trips t WHERE t.driver_id = u.id AND t.status = 'completed'),
			u.id_verified_at IS NOT NULL, EXISTS (SELECT 1 FROM bank_accounts ba WHERE ba.user_id = u.id),
			EXISTS (SELECT 1 FROM restrictions r WHERE r.user_id = u.id AND r.kind = 'block' AND r.lifted_at IS NULL), u.created_at
		FROM users u
		LEFT JOIN drivers d ON d.user_id = u.id
		WHERE ($4 = '' OR COALESCE(u.admin_role, u.role) = $4) AND ($1 = '' OR (u.deleted_at IS NULL AND `+listing.Person+`))
			AND ($5::timestamptz IS NULL OR (u.created_at, u.id) < ($5, NULLIF($6, '')::uuid))
		ORDER BY u.created_at DESC, u.id DESC LIMIT $7`,
		listing.Escape(q.Q), listing.Phone(q.Q), listing.Plate(q.Q), q.Filter, q.After.Time(), q.After.ID, listing.PageSize+1)
	if err != nil {
		return nil, nil, err
	}
	us, err := pgx.CollectRows(rows, func(row pgx.CollectableRow) (UserRow, error) {
		var u UserRow
		err := row.Scan(&u.ID, &u.Email, &u.FullName, &u.Phone, &u.Role, &u.DriverStatus, &u.Trips, &u.Verified, &u.BankOnFile, &u.Blocked, &u.CreatedAt)
		return u, err
	})
	if err != nil {
		return nil, nil, err
	}
	us, next := listing.Cut(us, func(u UserRow) listing.Cursor { return listing.Cursor{At: u.CreatedAt, ID: u.ID} })
	return us, next, nil
}
