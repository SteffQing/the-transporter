package admin

import (
	"context"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"
)

// Read-only reporting queries for the admin dashboard.
type store struct{ pool *pgxpool.Pool }

type Money struct {
	GrossTodayKobo    int64 `json:"gross_today_kobo"` // fares from completed bookings
	Gross7dKobo       int64 `json:"gross_7d_kobo"`
	Gross30dKobo      int64 `json:"gross_30d_kobo"`
	Commission7dKobo  int64 `json:"commission_7d_kobo"`
	Commission30dKobo int64 `json:"commission_30d_kobo"`
	HeldKobo          int64 `json:"held_kobo"`         // paid for trips that haven't happened yet
	WalletFloatKobo   int64 `json:"wallet_float_kobo"` // passengers' unspent balances
	DriverOwedKobo    int64 `json:"driver_owed_kobo"`  // driver earnings not yet paid out
	TopUpsTodayKobo   int64 `json:"topups_today_kobo"`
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

type LedgerRow struct {
	ID         int64     `json:"id"`
	Email      string    `json:"email"`
	Kind       string    `json:"kind"`
	AmountKobo int64     `json:"amount_kobo"`
	Reference  string    `json:"reference"`
	CreatedAt  time.Time `json:"created_at"`
}

type UserRow struct {
	ID           string    `json:"id"`
	Email        string    `json:"email"`
	FullName     string    `json:"full_name"`
	Phone        *string   `json:"phone"`
	Role         string    `json:"role"`
	DriverStatus *string   `json:"driver_status"`
	Trips        int       `json:"trips"`
	BalanceKobo  int64     `json:"balance_kobo"`
	CreatedAt    time.Time `json:"created_at"`
}

// Lagos time: "today" means a Nigerian day, not a UTC one.
const today = `(now() AT TIME ZONE 'Africa/Lagos')::date`

func (s *store) money(ctx context.Context, commissionPct int64) (Money, error) {
	var m Money
	err := s.pool.QueryRow(ctx, `
		SELECT
			COALESCE(SUM(amount_kobo) FILTER (WHERE status = 'completed' AND (ended_at AT TIME ZONE 'Africa/Lagos')::date = `+today+`), 0),
			COALESCE(SUM(amount_kobo) FILTER (WHERE status = 'completed' AND ended_at > now() - interval '7 days'), 0),
			COALESCE(SUM(amount_kobo) FILTER (WHERE status = 'completed' AND ended_at > now() - interval '30 days'), 0),
			COALESCE(SUM(amount_kobo) FILTER (WHERE status = 'confirmed'), 0)
		FROM bookings`).Scan(&m.GrossTodayKobo, &m.Gross7dKobo, &m.Gross30dKobo, &m.HeldKobo)
	if err != nil {
		return m, err
	}
	m.Commission7dKobo = m.Gross7dKobo * commissionPct / 100
	m.Commission30dKobo = m.Gross30dKobo * commissionPct / 100
	err = s.pool.QueryRow(ctx, `
		SELECT
			COALESCE(SUM(w.balance_kobo) FILTER (WHERE u.role <> 'driver'), 0),
			COALESCE(SUM(w.balance_kobo) FILTER (WHERE u.role = 'driver'), 0)
		FROM wallets w JOIN users u ON u.id = w.user_id`).Scan(&m.WalletFloatKobo, &m.DriverOwedKobo)
	if err != nil {
		return m, err
	}
	err = s.pool.QueryRow(ctx, `SELECT COALESCE(SUM(amount_kobo), 0) FROM ledger_entries
		WHERE kind = 'topup' AND (created_at AT TIME ZONE 'Africa/Lagos')::date = `+today).Scan(&m.TopUpsTodayKobo)
	return m, err
}

func (s *store) people(ctx context.Context) (People, error) {
	var p People
	err := s.pool.QueryRow(ctx, `
		SELECT
			(SELECT count(*) FROM users WHERE role = 'rider'),
			(SELECT count(*) FROM users WHERE role = 'rider' AND created_at > now() - interval '7 days'),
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
		SELECT d::date, COALESCE(SUM(b.amount_kobo), 0), count(DISTINCT b.trip_id)
		FROM generate_series(`+today+` - ($1::int - 1), `+today+`, interval '1 day') d
		LEFT JOIN bookings b ON b.status = 'completed'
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

func (s *store) ledger(ctx context.Context, limit int) ([]LedgerRow, error) {
	rows, err := s.pool.Query(ctx, `SELECT l.id, u.email, l.kind, l.amount_kobo, l.reference, l.created_at
		FROM ledger_entries l JOIN users u ON u.id = l.user_id
		ORDER BY l.created_at DESC LIMIT $1`, limit)
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (LedgerRow, error) {
		var l LedgerRow
		err := row.Scan(&l.ID, &l.Email, &l.Kind, &l.AmountKobo, &l.Reference, &l.CreatedAt)
		return l, err
	})
}

func (s *store) users(ctx context.Context, role string) ([]UserRow, error) {
	rows, err := s.pool.Query(ctx, `
		SELECT u.id, u.email, u.full_name, u.phone, u.role, d.status,
			(SELECT count(*) FROM bookings b WHERE b.passenger_id = u.id AND b.status = 'completed')
				+ (SELECT count(*) FROM trips t WHERE t.driver_id = u.id AND t.status = 'completed'),
			COALESCE(w.balance_kobo, 0), u.created_at
		FROM users u
		LEFT JOIN drivers d ON d.user_id = u.id
		LEFT JOIN wallets w ON w.user_id = u.id
		WHERE ($1 = '' OR u.role = $1)
		ORDER BY u.created_at DESC LIMIT 500`, role)
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (UserRow, error) {
		var u UserRow
		err := row.Scan(&u.ID, &u.Email, &u.FullName, &u.Phone, &u.Role, &u.DriverStatus, &u.Trips, &u.BalanceKobo, &u.CreatedAt)
		return u, err
	})
}
