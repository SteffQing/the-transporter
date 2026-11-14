package trip

import "testing"

func TestHappyPath(t *testing.T) {
	s := Requested
	for _, a := range []Action{Accept, Arrive, Start, Complete} {
		next, err := Next(s, a)
		if err != nil {
			t.Fatalf("%s from %s: %v", a, s, err)
		}
		s = next
	}
	if s != Completed {
		t.Fatalf("ended at %s, want completed", s)
	}
}

func TestIllegalTransitions(t *testing.T) {
	illegal := []struct {
		from Status
		a    Action
	}{
		{Requested, Start}, // can't start before a driver accepts
		{Requested, Complete},
		{Matched, Accept},    // already accepted
		{Matched, Start},     // must arrive first
		{InProgress, Cancel}, // rider is on board
		{Completed, Cancel},
		{Cancelled, Accept},
	}
	for _, c := range illegal {
		if _, err := Next(c.from, c.a); err == nil {
			t.Errorf("%s from %s should be illegal", c.a, c.from)
		}
	}
}

func TestCancelRules(t *testing.T) {
	if !riderMayCancel(Requested) || !riderMayCancel(DriverArrived) || riderMayCancel(InProgress) {
		t.Error("rider cancel rules wrong")
	}
	if driverMayCancel(Requested) || !driverMayCancel(Matched) || driverMayCancel(InProgress) {
		t.Error("driver cancel rules wrong")
	}
}

func TestEveryReachableStatusHasTimestamp(t *testing.T) {
	for _, actions := range transitions {
		for _, to := range actions {
			if timestampColumn(to) == "" {
				t.Errorf("no timestamp column for %s", to)
			}
		}
	}
}
