package trip

import "testing"

func TestSeatsFree(t *testing.T) {
	// 4 seats, stops 0..3 (segments 0, 1, 2)
	bookings := []held{
		{board: 0, alight: 2, seats: 2}, // segments 0,1
		{board: 1, alight: 3, seats: 1}, // segments 1,2
	}
	cases := []struct {
		name          string
		board, alight int
		want          int
	}{
		{"first segment only", 0, 1, 2},
		{"busiest segment decides", 0, 3, 1},
		{"after the first rider gets off", 2, 3, 3},
		{"middle segment", 1, 2, 1},
	}
	for _, c := range cases {
		if got := seatsFree(4, bookings, c.board, c.alight); got != c.want {
			t.Errorf("%s: got %d, want %d", c.name, got, c.want)
		}
	}
}

func TestSeatsFreedAtDropoffCanBeReused(t *testing.T) {
	// Full car to stop 1, then everyone leaves: stop 1 onwards is empty.
	bookings := []held{{board: 0, alight: 1, seats: 4}}
	if got := seatsFree(4, bookings, 0, 2); got != 0 {
		t.Fatalf("overlap with full segment: got %d, want 0", got)
	}
	if got := seatsFree(4, bookings, 1, 2); got != 4 {
		t.Fatalf("after drop-off: got %d, want 4", got)
	}
}

func TestBookingRulesTable(t *testing.T) {
	for from, tos := range bookingTransitions {
		for _, to := range tos {
			if from == to {
				t.Errorf("%s -> %s is a no-op transition", from, to)
			}
		}
	}
	if canMove(Confirmed, Pending) || canMove(Completed, Cancelled) || !canMove(Approved, Released) {
		t.Fatal("booking transition rules are wrong")
	}
}
