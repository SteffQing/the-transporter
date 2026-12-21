package pricing

import (
	"fmt"
	"slices"
	"strconv"
	"strings"
	"time"
)

// CancelStep is one late-cancellation rule: a passenger who cancels a paid
// booking less than Within before pickup gets RefundPct of the fare back.
type CancelStep struct {
	Within    time.Duration
	RefundPct int64
}

// ParseCancelSteps reads "24h:75,2h:50": under 24 hours 75% comes back, under
// 2 hours 50%. Earlier than every step, or with no steps, it is all of it.
func ParseCancelSteps(s string) ([]CancelStep, error) {
	var out []CancelStep
	for _, part := range strings.Split(s, ",") {
		part = strings.TrimSpace(part)
		if part == "" {
			continue
		}
		within, pct, ok := strings.Cut(part, ":")
		d, derr := time.ParseDuration(strings.TrimSpace(within))
		n, nerr := strconv.ParseInt(strings.TrimSpace(pct), 10, 64)
		if !ok || derr != nil || nerr != nil || d <= 0 || n < 0 || n > 100 {
			return nil, fmt.Errorf("%q should look like 24h:75 (time before pickup, percent refunded)", part)
		}
		out = append(out, CancelStep{d, n})
	}
	slices.SortFunc(out, func(a, b CancelStep) int { return int((a.Within - b.Within) / time.Second) })
	for i := 1; i < len(out); i++ {
		if out[i].Within == out[i-1].Within || out[i].RefundPct < out[i-1].RefundPct {
			return nil, fmt.Errorf("cancelling earlier can't give back less than cancelling later")
		}
	}
	return out, nil
}

// CancelSplit returns (refund to the passenger, fee kept) when a paid booking
// is cancelled with `left` to go before pickup.
func (r Rates) CancelSplit(amountKobo int64, left time.Duration) (refund, fee int64) {
	for _, step := range r.LateCancel { // shortest first
		if left < step.Within {
			refund = amountKobo * step.RefundPct / 100
			return refund, amountKobo - refund
		}
	}
	return amountKobo, 0
}
