package trip

import (
	"context"
	"log/slog"
	"time"
)

// RunWorker handles the clock-driven rules every 30 seconds:
//   - approved but not paid by pay_by: seat released
//   - still pending when the car reaches the pickup stop: request expired
//
// Runs inside the API process (one server, no job queue needed).
func (s *Service) RunWorker(ctx context.Context) {
	tick := time.NewTicker(30 * time.Second)
	defer tick.Stop()
	for {
		s.sweep(ctx)
		select {
		case <-ctx.Done():
			return
		case <-tick.C:
		}
	}
}

func (s *Service) sweep(ctx context.Context) {
	type ended struct{ id, passenger, status string }
	rows, err := s.pool.Query(ctx, `
		UPDATE bookings SET status = 'released', ended_at = now()
		WHERE status = 'approved' AND pay_by < now()
		RETURNING id, passenger_id, status`)
	if err != nil {
		slog.Error("worker: release unpaid", "err", err)
		return
	}
	var done []ended
	for rows.Next() {
		var e ended
		if rows.Scan(&e.id, &e.passenger, &e.status) == nil {
			done = append(done, e)
		}
	}
	rows.Close()

	rows, err = s.pool.Query(ctx, `
		UPDATE bookings b SET status = 'expired', ended_at = now()
		FROM trips t, trip_stops st
		WHERE b.status = 'pending' AND t.id = b.trip_id AND st.trip_id = b.trip_id AND st.seq = b.board_seq
		  AND t.departure_at + st.minutes_after_start * interval '1 minute' < now()
		RETURNING b.id, b.passenger_id, b.status`)
	if err != nil {
		slog.Error("worker: expire pending", "err", err)
		return
	}
	for rows.Next() {
		var e ended
		if rows.Scan(&e.id, &e.passenger, &e.status) == nil {
			done = append(done, e)
		}
	}
	rows.Close()

	for _, e := range done {
		s.notify.Send(e.passenger, "booking."+e.status, map[string]string{"booking_id": e.id})
	}
}
