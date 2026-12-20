package trip

import "testing"

func TestSeatsFree(t *testing.T) {
	// 4 seats on a 10 km route (positions in metres from the start).
	bookings := []held{
		{boardM: 0, alightM: 5000, seats: 2},
		{boardM: 3000, alightM: 10000, seats: 1},
	}
	cases := []struct {
		name          string
		board, alight int
		want          int
	}{
		{"first stretch only", 0, 2500, 2},
		{"busiest stretch decides", 0, 10000, 1},
		{"after the first rider gets off", 5000, 10000, 3},
		{"overlap in the middle", 3500, 4500, 1},
	}
	for _, c := range cases {
		if got := seatsFree(4, bookings, c.board, c.alight); got != c.want {
			t.Errorf("%s: got %d, want %d", c.name, got, c.want)
		}
	}
}

func TestSeatsFreedAtDropoffCanBeReused(t *testing.T) {
	// Full car for the first 5 km, then everyone gets off: the rest is empty.
	bookings := []held{{boardM: 0, alightM: 5000, seats: 4}}
	if got := seatsFree(4, bookings, 0, 8000); got != 0 {
		t.Fatalf("overlap with full stretch: got %d, want 0", got)
	}
	if got := seatsFree(4, bookings, 5000, 10000); got != 4 {
		t.Fatalf("after drop-off: got %d, want 4", got)
	}
	if got := seatsFree(4, bookings, 6000, 12000); got != 4 {
		t.Fatalf("boarding after drop-off: got %d, want 4", got)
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
