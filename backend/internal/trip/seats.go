package trip

// Seats are counted along the route: a booking occupies its seat from the
// metre the passenger boards to the metre they get off. Someone who gets off
// frees their seat for anyone boarding after that point. A stretch is only
// "full" where every seat is taken at the same time.

// held is a booking that occupies seats, at positions along the route in metres.
type held struct {
	boardM, alightM, seats int
}

// seatsFree returns the seats free on the stretch between boardM and alightM:
// the smallest number free at any point of that stretch. Occupancy only rises
// where a held booking boards, so checking the start and every boarding point
// inside the stretch is enough.
func seatsFree(total int, bookings []held, boardM, alightM int) int {
	usedAt := func(at int) int {
		used := 0
		for _, b := range bookings {
			if b.boardM <= at && at < b.alightM {
				used += b.seats
			}
		}
		return used
	}
	peak := usedAt(boardM)
	for _, b := range bookings {
		if b.boardM > boardM && b.boardM < alightM {
			if used := usedAt(b.boardM); used > peak {
				peak = used
			}
		}
	}
	free := total - peak
	if free < 0 {
		return 0
	}
	return free
}
