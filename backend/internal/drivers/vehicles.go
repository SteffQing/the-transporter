package drivers

import (
	"context"
	"strings"

	"github.com/jackc/pgx/v5"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// VehicleInput is the body of apply: the one vehicle a driver drives.
type VehicleInput struct {
	VehicleMake  string `json:"vehicle_make"`
	VehicleModel string `json:"vehicle_model"`
	VehicleColor string `json:"vehicle_color"`
	PlateNumber  string `json:"plate_number"`
	Seats        int    `json:"seats"`
	VehicleType  string `json:"vehicle_type"`
}

// Clean checks the input and returns the vehicle fields of a Driver.
func (in VehicleInput) Clean() (Driver, error) {
	d := Driver{
		VehicleMake:  strings.TrimSpace(in.VehicleMake),
		VehicleModel: strings.TrimSpace(in.VehicleModel),
		VehicleColor: strings.TrimSpace(in.VehicleColor),
		PlateNumber:  strings.ToUpper(strings.TrimSpace(in.PlateNumber)),
		Seats:        in.Seats,
	}
	if d.VehicleMake == "" || d.VehicleModel == "" || d.PlateNumber == "" {
		return Driver{}, httpx.BadRequest("vehicle_make, vehicle_model and plate_number are required")
	}
	t, err := CheckVehicle(in.VehicleType, in.Seats)
	if err != nil {
		return Driver{}, err
	}
	d.VehicleType = t
	return d, nil
}

// Papers lets the vehicle's papers go with it. The verification service does
// this; it is an interface so this package doesn't import that one.
type Papers interface {
	WithdrawVehicle(ctx context.Context, tx pgx.Tx, userID string) (after func(), err error)
}

// DeleteVehicle empties the driver's vehicle. A vehicle is never edited: the
// driver deletes it and applies again with the new one. Its papers go with
// it, so the new vehicle needs its own, and until then they can't publish.
func (s *Store) DeleteVehicle(ctx context.Context, driverID string, papers Papers) error {
	var after func()
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		tag, err := tx.Exec(ctx, `UPDATE drivers SET vehicle_make = '', vehicle_model = '', vehicle_color = '', plate_number = ''
			WHERE user_id = $1 AND plate_number <> ''`, driverID)
		if err != nil {
			return err
		}
		if tag.RowsAffected() == 0 {
			return httpx.NotFound("you have no vehicle to delete")
		}
		if papers == nil {
			return nil
		}
		after, err = papers.WithdrawVehicle(ctx, tx, driverID)
		return err
	})
	if err == nil && after != nil {
		after()
	}
	return err
}
