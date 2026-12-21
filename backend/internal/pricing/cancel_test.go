package pricing

import (
	"testing"
	"time"
)

func TestCancelSplit(t *testing.T) {
	steps, err := ParseCancelSteps(" 24h:75, 2h:50 ")
	if err != nil {
		t.Fatal(err)
	}
	r := Rates{LateCancel: steps}
	for _, c := range []struct {
		left        time.Duration
		refund, fee int64
	}{
		{48 * time.Hour, 100000, 0},
		{24 * time.Hour, 100000, 0}, // exactly a day is still early enough
		{23 * time.Hour, 75000, 25000},
		{2 * time.Hour, 75000, 25000},
		{time.Hour, 50000, 50000},
		{-time.Minute, 50000, 50000},
	} {
		if refund, fee := r.CancelSplit(100000, c.left); refund != c.refund || fee != c.fee {
			t.Errorf("%s before: got %d back and %d kept, want %d and %d", c.left, refund, fee, c.refund, c.fee)
		}
	}
	if refund, fee := (Rates{}).CancelSplit(100000, 0); refund != 100000 || fee != 0 {
		t.Errorf("without rules: got %d back and %d kept, want everything back", refund, fee)
	}
	if refund, fee := r.CancelSplit(33333, time.Hour); refund+fee != 33333 {
		t.Errorf("kobo went missing: %d + %d", refund, fee)
	}
}

func TestParseCancelStepsRefusesNonsense(t *testing.T) {
	for _, s := range []string{"24h", "24:75", "2h:150", "-2h:50", "24h:50,2h:75", "2h:50,2h:40"} {
		if got, err := ParseCancelSteps(s); err == nil {
			t.Errorf("%q was accepted as %v", s, got)
		}
	}
	if got, err := ParseCancelSteps(""); err != nil || len(got) != 0 {
		t.Errorf("empty = %v, %v; want no rules", got, err)
	}
}
