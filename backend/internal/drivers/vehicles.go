package drivers

import (
	"context"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/restrict"
)

// Vehicle is one of a driver's vehicles. The first one (the oldest) is the one
// trips use; its details are copied onto the drivers row.
type Vehicle struct {
	ID           string    `json:"id"`
	VehicleMake  string    `json:"vehicle_make"`
	VehicleModel string    `json:"vehicle_model"`
	VehicleColor string    `json:"vehicle_color"`
	PlateNumber  string    `json:"plate_number"`
	Seats        int       `json:"seats"`
	VehicleType  string    `json:"vehicle_type"`
	CreatedAt    time.Time `json:"created_at"`
}

// VehicleInput is the body of apply and of adding a vehicle.
type VehicleInput struct {
	VehicleMake  string `json:"vehicle_make"`
	VehicleModel string `json:"vehicle_model"`
	VehicleColor string `json:"vehicle_color"`
	PlateNumber  string `json:"plate_number"`
	Seats        int    `json:"seats"`
	VehicleType  string `json:"vehicle_type"`
}

// Clean checks the input and returns it as a Vehicle, ready to save.
func (in VehicleInput) Clean() (Vehicle, error) {
	v := Vehicle{
		VehicleMake:  strings.TrimSpace(in.VehicleMake),
		VehicleModel: strings.TrimSpace(in.VehicleModel),
		VehicleColor: strings.TrimSpace(in.VehicleColor),
		PlateNumber:  strings.ToUpper(strings.TrimSpace(in.PlateNumber)),
		Seats:        in.Seats,
	}
	if v.VehicleMake == "" || v.VehicleModel == "" || v.PlateNumber == "" {
		return Vehicle{}, httpx.BadRequest("vehicle_make, vehicle_model and plate_number are required")
	}
	t, err := CheckVehicle(in.VehicleType, in.Seats)
	if err != nil {
		return Vehicle{}, err
	}
	v.VehicleType = t
	return v, nil
}

const vehicleSelect = `SELECT id::text, vehicle_make, vehicle_model, vehicle_color, plate_number, seats, vehicle_type, created_at FROM vehicles`

func scanVehicle(row pgx.Row) (Vehicle, error) {
	var v Vehicle
	err := row.Scan(&v.ID, &v.VehicleMake, &v.VehicleModel, &v.VehicleColor, &v.PlateNumber, &v.Seats, &v.VehicleType, &v.CreatedAt)
	return v, err
}

// Vehicles is a driver's vehicles, the one trips use first.
func (s *Store) Vehicles(ctx context.Context, driverID string) ([]Vehicle, error) {
	rows, err := s.pool.Query(ctx, vehicleSelect+` WHERE driver_id = $1 ORDER BY created_at, id`, driverID)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	out := []Vehicle{}
	for rows.Next() {
		v, err := scanVehicle(rows)
		if err != nil {
			return nil, err
		}
		out = append(out, v)
	}
	return out, rows.Err()
}

// AddVehicle adds one more vehicle. A plate the driver already has is refused.
func (s *Store) AddVehicle(ctx context.Context, driverID string, v Vehicle) (Vehicle, error) {
	var saved Vehicle
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		if err := restrict.CheckBlocked(ctx, tx, driverID); err != nil {
			return err
		}
		var err error
		saved, err = scanVehicle(tx.QueryRow(ctx, `
			INSERT INTO vehicles (driver_id, vehicle_make, vehicle_model, vehicle_color, plate_number, seats, vehicle_type)
			VALUES ($1, $2, $3, $4, $5, $6, $7)
			RETURNING id::text, vehicle_make, vehicle_model, vehicle_color, plate_number, seats, vehicle_type, created_at`,
			driverID, v.VehicleMake, v.VehicleModel, v.VehicleColor, v.PlateNumber, v.Seats, v.VehicleType))
		if db.IsUniqueViolation(err) {
			return httpx.Conflict("you already added a vehicle with that plate number")
		}
		if err != nil {
			return err
		}
		return copyFirstVehicle(ctx, tx, driverID)
	})
	return saved, err
}

// DeleteVehicle removes one of the driver's own vehicles. Someone else's, or
// one that doesn't exist, is not found.
func (s *Store) DeleteVehicle(ctx context.Context, driverID, vehicleID string) error {
	return db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		tag, err := tx.Exec(ctx, `DELETE FROM vehicles WHERE id::text = $1 AND driver_id = $2`, vehicleID, driverID)
		if err != nil {
			return err
		}
		if tag.RowsAffected() == 0 {
			return httpx.NotFound("vehicle not found")
		}
		return copyFirstVehicle(ctx, tx, driverID)
	})
}

// copyFirstVehicle puts the first vehicle's details on the drivers row, where
// trips read them. With no vehicle left the details are emptied, and the
// driver can't publish until they add one.
func copyFirstVehicle(ctx context.Context, tx pgx.Tx, driverID string) error {
	tag, err := tx.Exec(ctx, `
		UPDATE drivers d SET vehicle_make = v.vehicle_make, vehicle_model = v.vehicle_model,
			vehicle_color = v.vehicle_color, plate_number = v.plate_number, seats = v.seats, vehicle_type = v.vehicle_type
		FROM (SELECT * FROM vehicles WHERE driver_id = $1 ORDER BY created_at, id LIMIT 1) v
		WHERE d.user_id = $1`, driverID)
	if err != nil || tag.RowsAffected() > 0 {
		return err
	}
	_, err = tx.Exec(ctx, `UPDATE drivers SET vehicle_make = '', vehicle_model = '', vehicle_color = '', plate_number = '' WHERE user_id = $1`, driverID)
	return err
}
