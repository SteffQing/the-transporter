package pricing

import "testing"

func TestFare(t *testing.T) {
	r := Rates{BaseKobo: 30000, PerKmKobo: 10000, CommissionPct: 15}
	cases := []struct {
		name      string
		distanceM int
		seats     int
		want      int64
	}{
		{"zero distance is base fare", 0, 1, 30000},
		{"5km one seat", 5000, 1, 80000},
		{"rounds up to N50", 5300, 1, 85000},
		{"two seats doubles", 5000, 2, 160000},
		{"seats below one treated as one", 5000, 0, 80000},
	}
	for _, c := range cases {
		if got := r.Fare(c.distanceM, c.seats); got != c.want {
			t.Errorf("%s: Fare(%d, %d) = %d, want %d", c.name, c.distanceM, c.seats, got, c.want)
		}
	}
}

func TestSplit(t *testing.T) {
	r := Rates{CommissionPct: 15}
	driver, platform := r.Split(100000)
	if driver != 85000 || platform != 15000 {
		t.Fatalf("Split = (%d, %d), want (85000, 15000)", driver, platform)
	}
}
