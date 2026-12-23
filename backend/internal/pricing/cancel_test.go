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

func TestCheckRates(t *testing.T) {
	step := func(h time.Duration, pct int64) CancelStep { return CancelStep{h * time.Hour, pct} }
	good, err := CheckRates(15, 50, []CancelStep{step(24, 75), step(2, 50)})
	if err != nil {
		t.Fatal(err)
	}
	if len(good) != 2 || good[0].Within != 2*time.Hour || good[1].Within != 24*time.Hour {
		t.Errorf("steps should come back shortest notice first: %v", good)
	}
	for _, edge := range [][2]int64{{0, 0}, {50, 100}} {
		if _, err := CheckRates(edge[0], edge[1], nil); err != nil {
			t.Errorf("commission %d and no-show %d should be allowed: %v", edge[0], edge[1], err)
		}
	}
	for name, c := range map[string]struct {
		commission, noShow int64
		steps              []CancelStep
	}{
		"commission too high":     {51, 50, nil},
		"commission below zero":   {-1, 50, nil},
		"no-show refund over 100": {15, 101, nil},
		"no-show refund below 0":  {15, -1, nil},
		"refund over 100":         {15, 50, []CancelStep{step(2, 101)}},
		"refund below 0":          {15, 50, []CancelStep{step(2, -5)}},
		"no time":                 {15, 50, []CancelStep{{0, 50}}},
		"negative time":           {15, 50, []CancelStep{{-time.Hour, 50}}},
		"more than 30 days":       {15, 50, []CancelStep{step(31*24, 50)}},
		"same time twice":         {15, 50, []CancelStep{step(2, 50), step(2, 60)}},
		"earlier gives back less": {15, 50, []CancelStep{step(2, 75), step(24, 50)}},
		"too many steps":          {15, 50, manySteps(11)},
	} {
		if got, err := CheckRates(c.commission, c.noShow, c.steps); err == nil {
			t.Errorf("%s was accepted as %v", name, got)
		}
	}
}

func manySteps(n int) []CancelStep {
	out := make([]CancelStep, n)
	for i := range out {
		out[i] = CancelStep{time.Duration(i+1) * time.Hour, int64(i * 5)}
	}
	return out
}
