// Package pricing turns a route into a fare. Pure functions, no I/O.
package pricing

// Rates are in kobo (N1 = 100 kobo) to avoid floating-point money.
type Rates struct {
	BaseKobo      int64
	PerKmKobo     int64
	CommissionPct int64
}

type Quote struct {
	FareKobo  int64 `json:"fare_kobo"`
	DistanceM int   `json:"distance_m"`
	DurationS int   `json:"duration_s"`
	Seats     int   `json:"seats"`
	Estimated bool  `json:"estimated"` // true when no stored road distance exists
}

// roundTo is the step fares are rounded up to (N50), so riders see clean prices.
const roundTo = 5000

// Fare = (base + per-km x km) x seats, rounded up to the nearest N50.
func (r Rates) Fare(distanceM, seats int) int64 {
	if seats < 1 {
		seats = 1
	}
	perSeat := r.BaseKobo + r.PerKmKobo*int64(distanceM)/1000
	total := perSeat * int64(seats)
	if rem := total % roundTo; rem != 0 {
		total += roundTo - rem
	}
	return total
}

// Split returns (driver earning, platform commission) for a fare.
func (r Rates) Split(fareKobo int64) (driver, platform int64) {
	platform = fareKobo * r.CommissionPct / 100
	return fareKobo - platform, platform
}
