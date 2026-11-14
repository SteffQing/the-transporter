package trip

import (
	"context"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

type Trip struct {
	ID             string     `json:"id"`
	RiderID        string     `json:"rider_id"`
	DriverID       *string    `json:"driver_id"`
	PickupPointID  int64      `json:"pickup_point_id"`
	DropoffPointID int64      `json:"dropoff_point_id"`
	Seats          int        `json:"seats"`
	Status         Status     `json:"status"`
	FareKobo       int64      `json:"fare_kobo"`
	PaymentMethod  string     `json:"payment_method"`
	CancelReason   *string    `json:"cancel_reason"`
	RequestedAt    time.Time  `json:"requested_at"`
	MatchedAt      *time.Time `json:"matched_at"`
	ArrivedAt      *time.Time `json:"arrived_at"`
	StartedAt      *time.Time `json:"started_at"`
	CompletedAt    *time.Time `json:"completed_at"`
	CancelledAt    *time.Time `json:"cancelled_at"`
}

// DriverInfo is what a rider sees about their driver.
type DriverInfo struct {
	UserID       string  `json:"user_id"`
	FullName     string  `json:"full_name"`
	Phone        *string `json:"phone"`
	VehicleMake  string  `json:"vehicle_make"`
	VehicleModel string  `json:"vehicle_model"`
	VehicleColor string  `json:"vehicle_color"`
	PlateNumber  string  `json:"plate_number"`
}

type store struct{ pool *pgxpool.Pool }

const tripCols = `id, rider_id, driver_id, pickup_point_id, dropoff_point_id, seats, status, fare_kobo,
	payment_method, cancel_reason, requested_at, matched_at, arrived_at, started_at, completed_at, cancelled_at`

func scanTrip(row pgx.Row) (Trip, error) {
	var t Trip
	err := row.Scan(&t.ID, &t.RiderID, &t.DriverID, &t.PickupPointID, &t.DropoffPointID, &t.Seats, &t.Status,
		&t.FareKobo, &t.PaymentMethod, &t.CancelReason, &t.RequestedAt, &t.MatchedAt, &t.ArrivedAt,
		&t.StartedAt, &t.CompletedAt, &t.CancelledAt)
	return t, err
}

func (s *store) insert(ctx context.Context, t Trip) (Trip, error) {
	out, err := scanTrip(s.pool.QueryRow(ctx, `
		INSERT INTO trips (rider_id, pickup_point_id, dropoff_point_id, seats, status, fare_kobo, payment_method)
		VALUES ($1, $2, $3, $4, $5, $6, $7) RETURNING `+tripCols,
		t.RiderID, t.PickupPointID, t.DropoffPointID, t.Seats, Requested, t.FareKobo, t.PaymentMethod))
	if db.IsUniqueViolation(err) {
		return out, httpx.Conflict("you already have an active trip")
	}
	return out, err
}

func (s *store) get(ctx context.Context, id string) (Trip, error) {
	t, err := scanTrip(s.pool.QueryRow(ctx, `SELECT `+tripCols+` FROM trips WHERE id = $1`, id))
	if db.IsNoRows(err) {
		return t, httpx.NotFound("trip not found")
	}
	return t, err
}

// list returns a user's trips (as rider, or as driver), newest first. An
// empty userID lists everyone's (admin), optionally filtered by status.
func (s *store) list(ctx context.Context, userID string, asDriver bool, status string, limit int) ([]Trip, error) {
	col := "rider_id"
	if asDriver {
		col = "driver_id"
	}
	rows, err := s.pool.Query(ctx, `SELECT `+tripCols+` FROM trips
		WHERE ($1 = '' OR `+col+`::text = $1) AND ($2 = '' OR status = $2)
		ORDER BY requested_at DESC LIMIT $3`, userID, status, limit)
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (Trip, error) { return scanTrip(row) })
}

// openForDriver returns the driver's active trip, if any.
func (s *store) openForDriver(ctx context.Context, driverID string) (Trip, bool, error) {
	t, err := scanTrip(s.pool.QueryRow(ctx, `SELECT `+tripCols+` FROM trips
		WHERE driver_id = $1 AND status IN ('matched', 'driver_arrived', 'in_progress')
		LIMIT 1`, driverID))
	if db.IsNoRows(err) {
		return t, false, nil
	}
	return t, err == nil, err
}

type change struct {
	from, to     Status
	actorID      *string // nil for system actions
	driverID     *string // set on accept
	cancelReason *string
}

// transition moves a trip from one status to the next, but only if it's still
// in the expected status. That check makes races (rider cancels while the
// driver accepts) safe: exactly one of them wins.
func (s *store) transition(ctx context.Context, q db.DBTX, id string, c change) (Trip, error) {
	t, err := scanTrip(q.QueryRow(ctx, `
		UPDATE trips SET
			status = $3,
			`+timestampColumn(c.to)+` = now(),
			driver_id = COALESCE($4, driver_id),
			cancel_reason = COALESCE($5, cancel_reason),
			cancelled_by = CASE WHEN $3 = 'cancelled' THEN $6::uuid ELSE cancelled_by END
		WHERE id = $1 AND status = $2
		RETURNING `+tripCols, id, c.from, c.to, c.driverID, c.cancelReason, c.actorID))
	if db.IsNoRows(err) {
		return t, httpx.Conflict("trip changed in the meantime; refresh and try again")
	}
	if err != nil {
		return t, err
	}
	_, err = q.Exec(ctx, `INSERT INTO trip_events (trip_id, from_status, to_status, actor_id) VALUES ($1, $2, $3, $4)`,
		id, c.from, c.to, c.actorID)
	return t, err
}

func (s *store) driverInfo(ctx context.Context, driverID string) (DriverInfo, error) {
	var d DriverInfo
	err := s.pool.QueryRow(ctx, `SELECT u.id, u.full_name, u.phone, d.vehicle_make, d.vehicle_model,
		d.vehicle_color, d.plate_number FROM drivers d JOIN users u ON u.id = d.user_id WHERE d.user_id = $1`, driverID).
		Scan(&d.UserID, &d.FullName, &d.Phone, &d.VehicleMake, &d.VehicleModel, &d.VehicleColor, &d.PlateNumber)
	return d, err
}
