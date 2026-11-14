package trip

// Seats are counted per segment: the stretch between two consecutive stops.
// A passenger riding stops 1 to 3 occupies segments 1 and 2. Someone who gets
// off at stop 2 frees their seat for someone boarding at stop 2. A trip is
// only "full" on the segments where every seat is taken.

// held is a booking that occupies seats (approved or confirmed).
type held struct {
	board, alight, seats int
}

// seatsFree returns the seats free on every segment between board and
// alight: the smallest count across those segments.
func seatsFree(total int, bookings []held, board, alight int) int {
	free := total
	for seg := board; seg < alight; seg++ {
		used := 0
		for _, b := range bookings {
			if b.board <= seg && seg < b.alight {
				used += b.seats
			}
		}
		if total-used < free {
			free = total - used
		}
	}
	if free < 0 {
		return 0
	}
	return free
}
