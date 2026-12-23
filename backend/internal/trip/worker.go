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
//   - about 10 minutes left to pay: one reminder
//   - still pending when the car reaches the pickup stop: request expired
//   - trip not started within startGrace of departure: cancelled, everyone refunded
//   - trip not completed within completeGrace of its last stop: completed
//     for the driver (boarded passengers pay, the rest are refunded)
//   - searches older than 90 days (the Routes page) deleted, every 6 hours
//
// Runs inside the API process (one server, no job queue needed).
func (s *Service) RunWorker(ctx context.Context) {
	tick := time.NewTicker(30 * time.Second)
	defer tick.Stop()
	var lastPrune time.Time
	for {
		if time.Since(lastPrune) >= 6*time.Hour {
			lastPrune = time.Now()
			if n, err := s.PruneSearches(ctx); err != nil {
				slog.Error("worker: delete old searches", "err", err)
			} else if n > 0 {
				slog.Info("worker: deleted old searches", "rows", n)
			}
		}
		s.remindToPay(ctx)
		s.sweep(ctx)
		s.sweepTrips(ctx)
		select {
		case <-ctx.Done():
			return
		case <-tick.C:
		}
	}
}

// remindToPay nudges once when time is nearly up. Seats whose whole window is
// short are left out: the approval only just told them.
func (s *Service) remindToPay(ctx context.Context) {
	rows, err := s.pool.Query(ctx, `
		UPDATE bookings SET pay_soon_at = now()
		WHERE status = 'approved' AND pay_soon_at IS NULL
		  AND pay_by > now() AND pay_by <= now() + interval '10 minutes'
		  AND pay_by - COALESCE(decided_at, created_at) > interval '15 minutes'
		RETURNING id, trip_id, passenger_id`)
	if err != nil {
		slog.Error("worker: remind to pay", "err", err)
		return
	}
	type due struct{ id, trip, passenger string }
	found, err := pgx.CollectRows(rows, func(row pgx.CollectableRow) (due, error) {
		var d due
		err := row.Scan(&d.id, &d.trip, &d.passenger)
		return d, err
	})
	if err != nil {
		slog.Error("worker: remind to pay", "err", err)
		return
	}
	for _, d := range found {
		s.notify.Send(d.passenger, "booking.pay_soon", map[string]string{"booking_id": d.id, "trip_id": d.trip})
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
		UPDATE bookings SET status = 'expired', ended_at = now()
		WHERE status = 'pending' AND board_at < now()
		RETURNING id, passenger_id, status`)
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
