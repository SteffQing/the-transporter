package trip

import (
	"context"
	"log/slog"
	"time"

	"github.com/jackc/pgx/v5"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
)

// Without these a trip its driver forgot (or abandoned) would hold
// passengers' money for good.
const (
	startGrace    = time.Hour     // after departure, for the driver to start
	completeGrace = 6 * time.Hour // after the last stop's planned time, for the driver to complete
)

const neverStarted = "the driver didn't start the trip"

// RunWorker handles the clock-driven rules every 30 seconds:
//   - approved but not paid by pay_by: seat released
//   - still pending when the car reaches the pickup stop: request expired
//   - trip not started within startGrace of departure: cancelled, everyone refunded
//   - trip not completed within completeGrace of its last stop: completed
//     for the driver (boarded passengers pay, the rest are refunded)
//
// Runs inside the API process (one server, no job queue needed).
func (s *Service) RunWorker(ctx context.Context) {
	tick := time.NewTicker(30 * time.Second)
	defer tick.Stop()
	for {
		s.sweep(ctx)
		s.sweepTrips(ctx)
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

// sweepTrips ends trips their driver left hanging. Each trip is handled in
// its own transaction, with the status re-checked under the row lock, so a
// driver acting at the same moment simply wins or loses cleanly.
func (s *Service) sweepTrips(ctx context.Context) {
	unstarted, unfinished, err := s.store.overdueTrips(ctx, startGrace, completeGrace)
	if err != nil {
		slog.Error("worker: overdue trips", "err", err)
		return
	}
	for _, id := range unstarted {
		var off tripEnd
		var acted bool
		err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
			t, err := s.store.getTrip(ctx, tx, id, true)
			if err != nil || t.Status != Published {
				return err
			}
			acted = true
			off, err = s.cancelTx(ctx, tx, t, []TripStatus{Published}, nil, neverStarted)
			return err
		})
		if err != nil {
			slog.Error("worker: cancel unstarted trip", "trip", id, "err", err)
			continue
		}
		if acted {
			slog.Info("worker: cancelled unstarted trip", "trip", id)
			s.afterCancel(off, true)
		}
	}
	for _, id := range unfinished {
		var done tripEnd
		var acted bool
		err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
			t, err := s.store.getTrip(ctx, tx, id, true)
			if err != nil || t.Status != InProgress {
				return err
			}
			acted = true
			done, err = s.completeTx(ctx, tx, t)
			return err
		})
		if err != nil {
			slog.Error("worker: complete unfinished trip", "trip", id, "err", err)
			continue
		}
		if acted {
			slog.Info("worker: completed unfinished trip", "trip", id)
			s.afterComplete(done)
			s.notify.Send(done.driverID, "trip.completed", map[string]string{"trip_id": id})
		}
	}
}
