// Package dbtest gives tests a real, empty, fully migrated Postgres database.
//
// Set TEST_DATABASE_URL to a Postgres with PostGIS whose user may create
// databases (the dev one from `make db` works). Without it, database tests
// are skipped. Each test gets its own database, dropped when the test ends.
package dbtest

import (
	"context"
	"fmt"
	"os"
	"sync/atomic"
	"testing"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/migrations"
)

var seq atomic.Int64

// New returns a pool on a fresh database with every migration applied.
func New(t *testing.T) *pgxpool.Pool {
	t.Helper()
	base := os.Getenv("TEST_DATABASE_URL")
	if base == "" {
		t.Skip("TEST_DATABASE_URL is not set; skipping database test")
	}
	ctx := context.Background()
	admin, err := pgx.Connect(ctx, base)
	if err != nil {
		t.Fatalf("connect to TEST_DATABASE_URL: %v", err)
	}
	name := fmt.Sprintf("tt_%d_%d_%d", os.Getpid(), time.Now().UnixNano(), seq.Add(1))
	if _, err := admin.Exec(ctx, "CREATE DATABASE "+name); err != nil {
		t.Fatalf("create test database: %v", err)
	}
	cfg, err := pgxpool.ParseConfig(base)
	if err != nil {
		t.Fatal(err)
	}
	cfg.ConnConfig.Database = name
	cfg.MaxConns = 5
	pool, err := pgxpool.NewWithConfig(ctx, cfg)
	if err != nil {
		t.Fatal(err)
	}
	t.Cleanup(func() {
		pool.Close()
		_, _ = admin.Exec(ctx, "DROP DATABASE IF EXISTS "+name+" WITH (FORCE)")
		_ = admin.Close(ctx)
	})
	if err := db.Migrate(ctx, pool, migrations.FS); err != nil {
		t.Fatalf("migrate: %v", err)
	}
	return pool
}

// ---------- seeding ----------
// Rows are written directly so tests can start from any state.

// User creates a user and returns their id.
func User(t *testing.T, pool *pgxpool.Pool, name string) string {
	t.Helper()
	var id string
	err := pool.QueryRow(context.Background(), `INSERT INTO users (email, full_name) VALUES ($1, $2) RETURNING id`,
		fmt.Sprintf("u%d@example.com", seq.Add(1)), name).Scan(&id)
	if err != nil {
		t.Fatalf("seed user: %v", err)
	}
	return id
}

// Driver registers userID as an approved driver with a 4-seat car.
func Driver(t *testing.T, pool *pgxpool.Pool, userID string) {
	t.Helper()
	_, err := pool.Exec(context.Background(), `INSERT INTO drivers (user_id, status, vehicle_make, vehicle_model, vehicle_color, plate_number, seats)
		VALUES ($1, 'approved', 'Toyota', 'Corolla', 'White', 'KJA 482 XA', 4) ON CONFLICT (user_id) DO NOTHING`, userID)
	if err != nil {
		t.Fatalf("seed driver: %v", err)
	}
}

// Trip creates a two-stop trip (Lokoja Main Market to Ganaja Junction, an
// hour apart) for a new driver and returns (tripID, driverID).
func Trip(t *testing.T, pool *pgxpool.Pool, status string, departure time.Time) (string, string) {
	t.Helper()
	ctx := context.Background()
	driver := User(t, pool, "Dele Driver")
	Driver(t, pool, driver)
	var id string
	err := pool.QueryRow(ctx, `INSERT INTO trips (driver_id, status, departure_at, seats_total, contribution_kobo, total_distance_m)
		VALUES ($1, $2, $3, 4, 100000, 10000) RETURNING id`, driver, status, departure).Scan(&id)
	if err != nil {
		t.Fatalf("seed trip: %v", err)
	}
	_, err = pool.Exec(ctx, `INSERT INTO trip_stops (trip_id, seq, name, area, city, location, minutes_after_start, distance_from_start_m)
		VALUES ($1, 0, 'Lokoja Main Market', 'Old Market', 'Lokoja', ST_SetSRID(ST_MakePoint(6.7429, 7.8023), 4326)::geography, 0, 0),
		       ($1, 1, 'Ganaja Junction', 'Ganaja', 'Lokoja', ST_SetSRID(ST_MakePoint(6.7230, 7.7820), 4326)::geography, 60, 10000)`, id)
	if err != nil {
		t.Fatalf("seed stops: %v", err)
	}
	return id, driver
}

// Booking is a seeded booking.
type Booking struct {
	ID, PassengerID, Code string
	AmountKobo            int64
}

// AddBooking puts a new passenger on a trip with a N1,000 booking in the
// given status (boarding code 4321) for the whole trip: Lokoja Main Market
// (0 m, at departure) to Ganaja Junction (10 km, an hour later). Approved
// bookings get an hour to pay.
func AddBooking(t *testing.T, pool *pgxpool.Pool, tripID, status string) Booking {
	t.Helper()
	b := Booking{PassengerID: User(t, pool, "Pat Passenger"), Code: "4321", AmountKobo: 100000}
	err := pool.QueryRow(context.Background(), `INSERT INTO bookings (trip_id, passenger_id, board_m, alight_m, board_name, alight_name,
			board_at, alight_at, board_lat, board_lng, alight_lat, alight_lng, seats, amount_kobo, status, pay_by, boarding_code)
		SELECT t.id, $2, 0, 10000, 'Lokoja Main Market', 'Ganaja Junction', t.departure_at, t.departure_at + interval '60 minutes',
			7.8023, 6.7429, 7.7820, 6.7230, 1, $3, $4, CASE WHEN $4 = 'approved' THEN now() + interval '1 hour' END, $5
		FROM trips t WHERE t.id = $1 RETURNING id`,
		tripID, b.PassengerID, b.AmountKobo, status, b.Code).Scan(&b.ID)
	if err != nil {
		t.Fatalf("seed booking: %v", err)
	}
	return b
}

// AddPayment gives a booking its collection account and returns
// (paymentID, accountNumber). status is "awaiting" or "paid"; a paid one
// has received the full amount.
func AddPayment(t *testing.T, pool *pgxpool.Pool, b Booking, status string) (int64, string) {
	t.Helper()
	acct := fmt.Sprintf("99%08d", seq.Add(1))
	received := int64(0)
	if status == "paid" {
		received = b.AmountKobo
	}
	var id int64
	err := pool.QueryRow(context.Background(), `INSERT INTO payments (booking_id, provider, provider_ref, account_number, account_name, bank_name,
			amount_kobo, expires_at, status, received_kobo, tsq_kobo, paid_at)
		VALUES ($1, 'mock', $2, $3, 'Transporter', 'Mock Bank', $4, now() + interval '1 hour', $5, $6, $6, CASE WHEN $5 = 'paid' THEN now() END)
		RETURNING id`, b.ID, "ref-"+acct, acct, b.AmountKobo, status, received).Scan(&id)
	if err != nil {
		t.Fatalf("seed payment: %v", err)
	}
	return id, acct
}

// One reads a single value, failing the test on error.
func One[T any](t *testing.T, pool *pgxpool.Pool, sql string, args ...any) T {
	t.Helper()
	var v T
	if err := pool.QueryRow(context.Background(), sql, args...).Scan(&v); err != nil {
		t.Fatalf("query %q: %v", sql, err)
	}
	return v
}
