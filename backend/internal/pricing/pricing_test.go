package pricing

import "testing"

func TestSegmentFare(t *testing.T) {
	const full = 650000 // N6,500 for the whole route
	cases := []struct {
		name           string
		segment, total int
		seats          int
		want           int64
	}{
		{"whole route costs the contribution", 120000, 120000, 1, 650000},
		{"half the route, half the price", 60000, 120000, 1, 325000},
		{"rounds up to the next N50", 10000, 120000, 1, 55000}, // 54,166.67 -> 55,000
		{"two seats doubles", 60000, 120000, 2, 650000},
		{"segment longer than route is capped", 130000, 120000, 1, 650000},
		{"zero total distance is free (invalid trip)", 1000, 0, 1, 0},
	}
	for _, c := range cases {
		if got := SegmentFare(full, c.segment, c.total, c.seats); got != c.want {
			t.Errorf("%s: got %d, want %d", c.name, got, c.want)
		}
	}
}

func TestMaxContribution(t *testing.T) {
	r := Rates{MaxKoboPerKm: 15000} // N150 per km
	if got := r.MaxContribution(120000); got != 1800000 {
		t.Fatalf("120km at N150/km: got %d, want 1800000", got)
	}
}

func TestSplit(t *testing.T) {
	driver, platform := Rates{CommissionPct: 15}.Split(100000)
	if driver != 85000 || platform != 15000 {
		t.Fatalf("Split = (%d, %d), want (85000, 15000)", driver, platform)
	}
}
