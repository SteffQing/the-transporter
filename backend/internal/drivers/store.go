package drivers

import (
	"context"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/activity"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/listing"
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

// Apply creates a pending driver profile, adds the vehicle to their list and
// marks the user a driver. Applying again with a plate they have updates that
// vehicle; a new plate adds one.
func (s *Store) Apply(ctx context.Context, d Driver) error {
	return db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		if err := restrict.CheckBlocked(ctx, tx, d.UserID); err != nil {
			return err
		}
		if _, err := tx.Exec(ctx, `INSERT INTO drivers (user_id) VALUES ($1) ON CONFLICT (user_id) DO NOTHING`, d.UserID); err != nil {
			return err
		}
		_, err := tx.Exec(ctx, `
			INSERT INTO vehicles (driver_id, vehicle_make, vehicle_model, vehicle_color, plate_number, seats, vehicle_type)
			VALUES ($1, $2, $3, $4, $5, $6, $7)
			ON CONFLICT (driver_id, plate_number) DO UPDATE SET
				vehicle_make = EXCLUDED.vehicle_make, vehicle_model = EXCLUDED.vehicle_model,
				vehicle_color = EXCLUDED.vehicle_color, seats = EXCLUDED.seats, vehicle_type = EXCLUDED.vehicle_type`,
			d.UserID, d.VehicleMake, d.VehicleModel, d.VehicleColor, d.PlateNumber, d.Seats, d.VehicleType)
		if err != nil {
			return err
		}
		if err := copyFirstVehicle(ctx, tx, d.UserID); err != nil {
			return err
		}
		_, err = tx.Exec(ctx, `UPDATE users SET role = 'driver' WHERE id = $1`, d.UserID)
		return err
	})
}

// List is one page of drivers, newest first. Those waiting for approval are the
// other way round: the longest wait is on top.
func (s *Store) List(ctx context.Context, q listing.Query) ([]Driver, *string, error) {
	order, past := "DESC", "<"
	if q.Filter == "pending" {
		order, past = "ASC", ">"
	}
	rows, err := s.pool.Query(ctx, driverSelect+` WHERE ($4 = '' OR d.status = $4) AND ($1 = '' OR `+listing.Person+`)
			AND ($5::timestamptz IS NULL OR (d.created_at, d.user_id) `+past+` ($5, NULLIF($6, '')::uuid))
		ORDER BY d.created_at `+order+`, d.user_id `+order+` LIMIT $7`,
		listing.Escape(q.Q), listing.Phone(q.Q), listing.Plate(q.Q), q.Filter, q.After.Time(), q.After.ID, listing.PageSize+1)
	if err != nil {
		return nil, nil, err
	}
	ds, err := pgx.CollectRows(rows, func(row pgx.CollectableRow) (Driver, error) { return scanDriver(row) })
	if err != nil {
		return nil, nil, err
	}
	ds, next := listing.Cut(ds, func(d Driver) listing.Cursor { return listing.Cursor{At: d.CreatedAt, ID: d.UserID} })
	return ds, next, nil
}

// LowRated is a driver whose passengers aren't happy.
type LowRated struct {
	UserID      string  `json:"user_id"`
	FullName    string  `json:"full_name"`
	Phone       *string `json:"phone"`
	PlateNumber string  `json:"plate_number"`
	Status      string  `json:"status"`
	Blocked     bool    `json:"blocked"`
	Rating      float64 `json:"rating"`
	Ratings     int     `json:"ratings"`
}

// Under lowRating, with at least enoughRatings so one bad day doesn't count.
const (
	lowRating     = 4.0
	enoughRatings = 5
)

// LowRated lists them, lowest first. Only what passengers gave them for driving
// counts, not what other drivers gave them as a passenger.
func (s *Store) LowRated(ctx context.Context) ([]LowRated, error) {
	rows, err := s.pool.Query(ctx, `SELECT u.id::text, u.full_name, u.phone, d.plate_number, d.status,
			EXISTS (SELECT 1 FROM restrictions x WHERE x.user_id = u.id AND x.kind = 'block' AND x.lifted_at IS NULL),
			avg(r.stars)::float8, count(*)::int
		FROM drivers d JOIN users u ON u.id = d.user_id
			JOIN ratings r ON r.to_user = u.id JOIN bookings b ON b.id = r.booking_id AND b.passenger_id <> u.id
		WHERE u.deleted_at IS NULL
		GROUP BY u.id, d.user_id HAVING count(*) >= $1 AND avg(r.stars) < $2::float8
		ORDER BY avg(r.stars), count(*) DESC, u.id LIMIT 200`, enoughRatings, lowRating)
	if err != nil {
		return nil, err
	}
	out, err := pgx.CollectRows(rows, pgx.RowToStructByPos[LowRated])
	if out == nil {
		out = []LowRated{}
	}
	return out, err
}

// Approve lets a driver publish, and ends a suspension if there is one.
func (s *Store) Approve(ctx context.Context, adminID, userID string) error {
	return db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		was, err := setStatus(ctx, tx, userID, "approved")
		if err != nil {
			return err
		}
		if _, err := restrict.Lift(ctx, tx, userID, restrict.Suspension, adminID); err != nil {
			return err
		}
		action := activity.DriverApproved
		if was == "suspended" {
			action = activity.DriverUnsuspended
		}
		return activity.Log(ctx, tx, activity.Entry{AdminID: adminID, Action: action, PersonID: userID})
	})
}

// Suspend stops a driver publishing trips, and the ones already published from
// taking new bookings (restrict.CheckDriver). Those trips, and the seats people
// already have on them, stay until an admin cancels them.
func (s *Store) Suspend(ctx context.Context, adminID, userID, reason string) error {
	return db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		if _, err := setStatus(ctx, tx, userID, "suspended"); err != nil {
			return err
		}
		if err := restrict.Add(ctx, tx, userID, restrict.Suspension, reason, adminID); err != nil {
			return err
		}
		return activity.Log(ctx, tx, activity.Entry{AdminID: adminID, Action: activity.DriverSuspended, PersonID: userID, Reason: reason})
	})
}

// setStatus returns the status it replaced.
func setStatus(ctx context.Context, tx pgx.Tx, userID, status string) (was string, err error) {
	err = tx.QueryRow(ctx, `SELECT d.status FROM drivers d JOIN users u ON u.id = d.user_id
		WHERE d.user_id = $1 AND u.deleted_at IS NULL FOR UPDATE OF d`, userID).Scan(&was)
	if db.IsNoRows(err) {
		return "", httpx.NotFound("driver not found")
	}
	if err != nil {
		return "", err
	}
	if was == status {
		return was, httpx.Conflict("this driver is already " + status)
	}
	_, err = tx.Exec(ctx, `UPDATE drivers SET status = $2 WHERE user_id = $1`, userID, status)
	return was, err
}
