package drivers

import (
	"fmt"
	"strings"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// Vehicle types and the most passenger seats (not counting the driver) each
// can register. This is the only place the limits live; migration 0019
// backfilled existing drivers with the same cut-offs.
const (
	TypeCar     = "car"
	TypeSUV     = "suv" // covers minivans
	TypeMinibus = "minibus"
	TypeBus     = "bus"
)

// SeatLimit is the passenger-seat limit of each vehicle type.
var SeatLimit = map[string]int{
	TypeCar:     4,
	TypeSUV:     7,
	TypeMinibus: 18,
	TypeBus:     60,
}

// typesBySize lists the types smallest first, to pick the smallest one that fits.
var typesBySize = []string{TypeCar, TypeSUV, TypeMinibus, TypeBus}

// TypeForSeats is the smallest vehicle type that carries this many passengers.
// More than a bus carries still answers "bus"; CheckVehicle rejects it.
func TypeForSeats(seats int) string {
	for _, t := range typesBySize {
		if seats <= SeatLimit[t] {
			return t
		}
	}
	return TypeBus
}

// article is the article for a vehicle type in a sentence ("an suv").
func article(t string) string {
	if t == TypeSUV {
		return "an"
	}
	return "a"
}

// CheckVehicle settles the vehicle type for a driver's registration. An empty
// type is derived from the seats; a given one must be known and must be able
// to carry that many passengers. Errors are written for the person filling in
// the form.
func CheckVehicle(vehicleType string, seats int) (string, error) {
	max := SeatLimit[TypeBus]
	if seats < 1 {
		return "", httpx.BadRequest("seats must be at least 1")
	}
	if seats > max {
		return "", httpx.BadRequest(fmt.Sprintf("we can't register a vehicle with more than %d passenger seats", max))
	}
	t := strings.ToLower(strings.TrimSpace(vehicleType))
	if t == "" {
		return TypeForSeats(seats), nil
	}
	limit, ok := SeatLimit[t]
	if !ok {
		return "", httpx.BadRequest("vehicle_type must be car, suv, minibus or bus")
	}
	if seats > limit {
		return "", httpx.BadRequest(fmt.Sprintf("%s %s carries at most %d passengers, so %d seats is too many. Pick a bigger vehicle type or lower the seats.",
			article(t), t, limit, seats))
	}
	return t, nil
}
