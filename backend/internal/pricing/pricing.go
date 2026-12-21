// Package pricing holds the money maths. Pure functions, no I/O.
// All amounts are kobo (N1 = 100 kobo) to avoid floating-point money.
package pricing

// roundTo is the step prices are rounded up to (N50), so riders see clean numbers.
const roundTo = 5000

type Rates struct {
	CommissionPct int64
	// Guardrail that keeps driver-set prices at cost-sharing levels, not
	// commercial fares: the full-route contribution per seat can't exceed
	// this many kobo per km.
	MaxKoboPerKm int64
	// What a passenger who paid but didn't show up gets back, as a percent
	// of the fare. The rest is the no-show fee, shared like a normal fare.
	NoShowRefundPct int64
	// What a passenger who cancels a paid booking late gets back, shortest
	// notice first (see ParseCancelSteps). Empty: always the full fare.
	LateCancel []CancelStep
}

// SegmentFare is what a passenger pays to ride part of a trip: the driver's
// full-route contribution scaled by the share of the route they cover,
// times seats, rounded up to N50. Riding the whole route costs exactly the
// contribution (per seat).
func SegmentFare(contributionKobo int64, segmentM, totalM, seats int) int64 {
	if totalM <= 0 || segmentM <= 0 {
		return 0
	}
	if segmentM > totalM {
		segmentM = totalM
	}
	if seats < 1 {
		seats = 1
	}
	perSeat := ceilDiv(contributionKobo*int64(segmentM), int64(totalM))
	return roundUp(perSeat) * int64(seats)
}

// MaxContribution is the most a driver may ask per seat for a route of this length.
func (r Rates) MaxContribution(totalM int) int64 {
	return roundUp(r.MaxKoboPerKm * int64(totalM) / 1000)
}

// Split returns (driver earning, platform commission) for an amount.
func (r Rates) Split(amountKobo int64) (driver, platform int64) {
	platform = amountKobo * r.CommissionPct / 100
	return amountKobo - platform, platform
}

// NoShowSplit returns (refund to the passenger, fee kept) for a no-show.
func (r Rates) NoShowSplit(amountKobo int64) (refund, fee int64) {
	pct := min(max(r.NoShowRefundPct, 0), 100)
	refund = amountKobo * pct / 100
	return refund, amountKobo - refund
}

func ceilDiv(a, b int64) int64 { return (a + b - 1) / b }

func roundUp(k int64) int64 {
	if rem := k % roundTo; rem != 0 {
		k += roundTo - rem
	}
	return k
}
