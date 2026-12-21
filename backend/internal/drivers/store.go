package drivers

import (
	"context"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/restrict"
)

type Driver struct {
	UserID          string    `json:"user_id"`
	FullName        string    `json:"full_name"`
	Phone           *string   `json:"phone"`
	Status          string    `json:"status"`
	VehicleMake     string    `json:"vehicle_make"`
	VehicleModel    string    `json:"vehicle_model"`
	VehicleColor    string    `json:"vehicle_color"`
	PlateNumber     string    `json:"plate_number"`
	Seats           int       `json:"seats"`
	VehicleType     string    `json:"vehicle_type"`
	IDVerified      bool      `json:"id_verified"`
	LicenceVerified bool      `json:"licence_verified"`
	VehicleVerified bool      `json:"vehicle_verified"`
	CreatedAt       time.Time `json:"created_at"`
}

type Store struct{ pool *pgxpool.Pool }

func NewStore(pool *pgxpool.Pool) *Store { return &Store{pool} }

const driverSelect = `SELECT d.user_id, u.full_name, u.phone, d.status, d.vehicle_make, d.vehicle_model,
	d.vehicle_color, d.plate_number, d.seats, d.vehicle_type, u.id_verified_at IS NOT NULL,
	d.licence_verified_at IS NOT NULL, d.vehicle_verified_at IS NOT NULL, d.created_at
	FROM drivers d JOIN users u ON u.id = d.user_id`

func scanDriver(row pgx.Row) (Driver, error) {
	var d Driver
	err := row.Scan(&d.UserID, &d.FullName, &d.Phone, &d.Status, &d.VehicleMake, &d.VehicleModel,
		&d.VehicleColor, &d.PlateNumber, &d.Seats, &d.VehicleType, &d.IDVerified, &d.LicenceVerified, &d.VehicleVerified, &d.CreatedAt)
	return d, err
}

func (s *Store) Get(ctx context.Context, userID string) (Driver, error) {
	d, err := scanDriver(s.pool.QueryRow(ctx, driverSelect+` WHERE d.user_id = $1`, userID))
	if db.IsNoRows(err) {
		return d, httpx.NotFound("no driver profile; apply first")
	}
	return d, err
}

// Apply creates or updates a pending driver profile and marks the user a driver.
func (s *Store) Apply(ctx context.Context, d Driver) error {
	return db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		if err := restrict.CheckBlocked(ctx, tx, d.UserID); err != nil {
			return err
		}
		_, err := tx.Exec(ctx, `
			INSERT INTO drivers (user_id, vehicle_make, vehicle_model, vehicle_color, plate_number, seats, vehicle_type)
			VALUES ($1, $2, $3, $4, $5, $6, $7)
			ON CONFLICT (user_id) DO UPDATE SET
				vehicle_make = EXCLUDED.vehicle_make, vehicle_model = EXCLUDED.vehicle_model,
				vehicle_color = EXCLUDED.vehicle_color, plate_number = EXCLUDED.plate_number,
				seats = EXCLUDED.seats, vehicle_type = EXCLUDED.vehicle_type`,
			d.UserID, d.VehicleMake, d.VehicleModel, d.VehicleColor, d.PlateNumber, d.Seats, d.VehicleType)
		if err != nil {
			return err
		}
		_, err = tx.Exec(ctx, `UPDATE users SET role = 'driver' WHERE id = $1 AND role = 'rider'`, d.UserID)
		return err
	})
}

func (s *Store) ListByStatus(ctx context.Context, status string) ([]Driver, error) {
	rows, err := s.pool.Query(ctx, driverSelect+` WHERE ($1 = '' OR d.status = $1) ORDER BY d.created_at`, status)
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (Driver, error) { return scanDriver(row) })
}

// Approve lets a driver publish, and ends a suspension if there is one.
func (s *Store) Approve(ctx context.Context, adminID, userID string) error {
	return db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		if err := setStatus(ctx, tx, userID, "approved"); err != nil {
			return err
		}
		_, err := restrict.Lift(ctx, tx, userID, restrict.Suspension, adminID)
		return err
	})
}

// Suspend stops a driver publishing new trips. The ones already published stay
// until an admin cancels them.
func (s *Store) Suspend(ctx context.Context, adminID, userID, reason string) error {
	return db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		if err := setStatus(ctx, tx, userID, "suspended"); err != nil {
			return err
		}
		return restrict.Add(ctx, tx, userID, restrict.Suspension, reason, adminID)
	})
}

func setStatus(ctx context.Context, tx pgx.Tx, userID, status string) error {
	var now string
	err := tx.QueryRow(ctx, `SELECT d.status FROM drivers d JOIN users u ON u.id = d.user_id
		WHERE d.user_id = $1 AND u.deleted_at IS NULL FOR UPDATE OF d`, userID).Scan(&now)
	if db.IsNoRows(err) {
		return httpx.NotFound("driver not found")
	}
	if err != nil {
		return err
	}
	if now == status {
		return httpx.Conflict("this driver is already " + status)
	}
	_, err = tx.Exec(ctx, `UPDATE drivers SET status = $2 WHERE user_id = $1`, userID, status)
	return err
}
