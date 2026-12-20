package trip

import (
	"context"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

type store struct{ pool *pgxpool.Pool }

// ---------- trips ----------

const tripCols = `id, driver_id, status, approval, departure_at, seats_total, contribution_kobo, total_distance_m, notes, cancel_reason`

func tripDest(t *Trip) []any {
	return []any{&t.ID, &t.DriverID, &t.Status, &t.Approval, &t.DepartureAt, &t.SeatsTotal, &t.ContributionKobo,
		&t.TotalDistanceM, &t.Notes, &t.CancelReason}
}

func scanTrip(row pgx.Row) (Trip, error) {
	var t Trip
	err := row.Scan(tripDest(&t)...)
	return t, err
}

func (s *store) insertTrip(ctx context.Context, tx pgx.Tx, t Trip) (string, error) {
	var id string
	err := tx.QueryRow(ctx, `INSERT INTO trips (driver_id, departure_at, seats_total, contribution_kobo, total_distance_m, notes, approval)
		VALUES ($1, $2, $3, $4, $5, $6, $7) RETURNING id`,
		t.DriverID, t.DepartureAt, t.SeatsTotal, t.ContributionKobo, t.TotalDistanceM, t.Notes, t.Approval).Scan(&id)
	if err != nil {
		return "", err
	}
	for _, st := range t.Stops {
		_, err := tx.Exec(ctx, `INSERT INTO trip_stops (trip_id, seq, name, area, city, location, minutes_after_start, distance_from_start_m)
			VALUES ($1, $2, $3, $4, $5, ST_SetSRID(ST_MakePoint($7, $6), 4326)::geography, $8, $9)`,
			id, st.Seq, st.Name, st.Area, st.City, st.Lat, st.Lng, st.MinutesAfterStart, st.DistanceFromStart)
		if err != nil {
			return "", err
		}
	}
	return id, nil
}

// getTrip loads a trip and its stops. forUpdate locks the trip row so seat
// counts can't change underneath us (used when approving bookings).
func (s *store) getTrip(ctx context.Context, q db.DBTX, id string, forUpdate bool) (Trip, error) {
	sql := `SELECT ` + tripCols + ` FROM trips WHERE id = $1`
	if forUpdate {
		sql += ` FOR UPDATE`
	}
	t, err := scanTrip(q.QueryRow(ctx, sql, id))
	if db.IsNoRows(err) {
		return t, httpx.NotFound("trip not found")
	}
	if err != nil {
		return t, err
	}
	t.Stops, err = s.stops(ctx, q, t)
	return t, err
}

func (s *store) stops(ctx context.Context, q db.DBTX, t Trip) ([]Stop, error) {
	rows, err := q.Query(ctx, `SELECT seq, name, area, city, ST_Y(location::geometry), ST_X(location::geometry),
			minutes_after_start, distance_from_start_m
		FROM trip_stops WHERE trip_id = $1 ORDER BY seq`, t.ID)
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (Stop, error) {
		var st Stop
		err := row.Scan(&st.Seq, &st.Name, &st.Area, &st.City, &st.Lat, &st.Lng, &st.MinutesAfterStart, &st.DistanceFromStart)
		st.At = t.DepartureAt.Add(time.Duration(st.MinutesAfterStart) * time.Minute)
		return st, err
	})
}

// match is a trip that serves the searched-for segment.
type match struct {
	tripID              string
	boardSeq, alightSeq int
}

// search finds published trips leaving within [from, to) with a boarding stop
// before an alighting stop. A stop matches when its city matches the searched
// city or (when the passenger's picked coordinates are given) when it is
// within stopMatchRadiusM of that point.
func (s *store) search(ctx context.Context, q SearchQuery, from, to time.Time) ([]match, error) {
	var fromLat, fromLng, toLat, toLng any
	if q.FromLat != nil && q.FromLng != nil {
		fromLat, fromLng = *q.FromLat, *q.FromLng
	}
	if q.ToLat != nil && q.ToLng != nil {
		toLat, toLng = *q.ToLat, *q.ToLng
	}
	pickupRadiusM := q.SearchRadiusKm * 1000
	if q.SearchRadiusKm <= 0 {
		pickupRadiusM = stopMatchRadiusM
	}
	rows, err := s.pool.Query(ctx, `
		SELECT DISTINCT ON (t.id) t.id, b.seq, a.seq
		FROM trips t
		JOIN trip_stops b ON b.trip_id = t.id
		JOIN trip_stops a ON a.trip_id = t.id AND a.seq > b.seq
		WHERE t.status = 'published'
		  AND t.departure_at >= $3 AND t.departure_at < $4
		  AND t.departure_at + b.minutes_after_start * interval '1 minute' > now()
		  AND (
		    ($5::float8 IS NOT NULL AND ST_DWithin(b.location,
		          ST_SetSRID(ST_MakePoint(COALESCE($6::float8, 0), COALESCE($5::float8, 0)), 4326)::geography, $7::float8))
		    OR ($5::float8 IS NULL AND b.city ILIKE $1)
		  )
		  AND (
		    a.city ILIKE $2
		    OR ($8::float8 IS NOT NULL AND ST_DWithin(a.location,
		          ST_SetSRID(ST_MakePoint(COALESCE($9::float8, 0), COALESCE($8::float8, 0)), 4326)::geography, $10::float8))
		  )
		ORDER BY t.id, b.seq, a.seq`,
		q.FromCity, q.ToCity, from, to, fromLat, fromLng, pickupRadiusM, toLat, toLng, stopMatchRadiusM)
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (match, error) {
		var m match
		err := row.Scan(&m.tripID, &m.boardSeq, &m.alightSeq)
		return m, err
	})
}

func (s *store) heldSeats(ctx context.Context, q db.DBTX, tripID string) ([]held, error) {
	rows, err := q.Query(ctx, `SELECT board_seq, alight_seq, seats FROM bookings
		WHERE trip_id = $1 AND status IN ('approved', 'confirmed')`, tripID)
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (held, error) {
		var h held
		err := row.Scan(&h.board, &h.alight, &h.seats)
		return h, err
	})
}

func (s *store) driverCard(ctx context.Context, driverID string) (DriverCard, error) {
	var c DriverCard
	var full string
	err := s.pool.QueryRow(ctx, `
		SELECT u.id, u.full_name, u.id_verified_at IS NOT NULL,
			d.vehicle_verified_at IS NOT NULL AND d.licence_verified_at IS NOT NULL,
			d.vehicle_make, d.vehicle_model, d.vehicle_color, d.plate_number,
			(SELECT avg(stars)::float8 FROM ratings WHERE to_user = u.id),
			(SELECT count(*) FROM trips WHERE driver_id = u.id AND status = 'completed')
		FROM users u JOIN drivers d ON d.user_id = u.id WHERE u.id = $1`, driverID).
		Scan(&c.UserID, &full, &c.IDVerified, &c.VehicleChecked, &c.VehicleMake, &c.VehicleModel,
			&c.VehicleColor, &c.PlateNumber, &c.Rating, &c.Trips)
	c.Name, c.Initials = shortName(full)
	return c, err
}

// shortName turns "Adebayo Okafor" into ("Adebayo O.", "AO") so passengers
// see a real name without the full surname.
func shortName(full string) (string, string) {
	parts := strings.Fields(full)
	switch len(parts) {
	case 0:
		return "Driver", "D"
	case 1:
		return parts[0], strings.ToUpper(parts[0][:1])
	}
	first, last := parts[0], parts[len(parts)-1]
	return first + " " + strings.ToUpper(last[:1]) + ".", strings.ToUpper(first[:1] + last[:1])
}

func (s *store) driverTrips(ctx context.Context, driverID string) ([]Trip, error) {
	rows, err := s.pool.Query(ctx, `SELECT `+tripCols+` FROM trips WHERE driver_id = $1
		ORDER BY (status IN ('published', 'in_progress')) DESC, departure_at DESC LIMIT 50`, driverID)
	if err != nil {
		return nil, err
	}
	trips, err := pgx.CollectRows(rows, func(row pgx.CollectableRow) (Trip, error) { return scanTrip(row) })
	if err != nil {
		return nil, err
	}
	for i := range trips {
		if trips[i].Stops, err = s.stops(ctx, s.pool, trips[i]); err != nil {
			return nil, err
		}
	}
	return trips, nil
}

func (s *store) setTripStatus(ctx context.Context, q db.DBTX, id string, from []TripStatus, to TripStatus, reason *string) error {
	col := map[TripStatus]string{InProgress: "started_at", TripDone: "completed_at", TripOff: "cancelled_at"}[to]
	tag, err := q.Exec(ctx, `UPDATE trips SET status = $2, `+col+` = now(), cancel_reason = COALESCE($4, cancel_reason)
		WHERE id = $1 AND status = ANY($3)`, id, to, from, reason)
	if err == nil && tag.RowsAffected() == 0 {
		return httpx.Conflict("the trip changed in the meantime; refresh and try again")
	}
	return err
}

// ---------- bookings ----------

const bookingCols = `id, trip_id, passenger_id, board_seq, alight_seq, seats, amount_kobo, status, pay_by, boarding_code, boarded_at, no_show_at, no_show_fee_kobo, cancel_reason, created_at`

func scanBooking(row pgx.Row) (Booking, error) {
	var b Booking
	err := row.Scan(&b.ID, &b.TripID, &b.PassengerID, &b.BoardSeq, &b.AlightSeq, &b.Seats, &b.AmountKobo,
		&b.Status, &b.PayBy, &b.BoardingCode, &b.BoardedAt, &b.NoShowAt, &b.NoShowFeeKobo, &b.CancelReason, &b.CreatedAt)
	return b, err
}

func collectBookings(rows pgx.Rows, err error) ([]Booking, error) {
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (Booking, error) { return scanBooking(row) })
}

func (s *store) insertBooking(ctx context.Context, q db.DBTX, b Booking) (Booking, error) {
	if b.Status == "" {
		b.Status = Pending
	}
	out, err := scanBooking(q.QueryRow(ctx, `
		INSERT INTO bookings (trip_id, passenger_id, board_seq, alight_seq, seats, amount_kobo, boarding_code, status, pay_by, decided_at)
		VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, CASE WHEN $8 = 'approved' THEN now() END) RETURNING `+bookingCols,
		b.TripID, b.PassengerID, b.BoardSeq, b.AlightSeq, b.Seats, b.AmountKobo, b.BoardingCode, b.Status, b.PayBy))
	if db.IsUniqueViolation(err) {
		return out, httpx.Conflict("you already have a request on this trip")
	}
	return out, err
}

func (s *store) getBooking(ctx context.Context, q db.DBTX, id string, forUpdate bool) (Booking, error) {
	sql := `SELECT ` + bookingCols + ` FROM bookings WHERE id = $1`
	if forUpdate {
		sql += ` FOR UPDATE`
	}
	b, err := scanBooking(q.QueryRow(ctx, sql, id))
	if db.IsNoRows(err) {
		return b, httpx.NotFound("booking not found")
	}
	return b, err
}

func (s *store) passengerBookings(ctx context.Context, passengerID string) ([]Booking, error) {
	return collectBookings(s.pool.Query(ctx, `SELECT `+bookingCols+` FROM bookings
		WHERE passenger_id = $1 ORDER BY created_at DESC LIMIT 50`, passengerID))
}

func (s *store) tripBookings(ctx context.Context, q db.DBTX, tripID string, statuses ...BookingStatus) ([]Booking, error) {
	if len(statuses) == 0 {
		return collectBookings(q.Query(ctx, `SELECT `+bookingCols+` FROM bookings WHERE trip_id = $1 ORDER BY created_at`, tripID))
	}
	return collectBookings(q.Query(ctx, `SELECT `+bookingCols+` FROM bookings
		WHERE trip_id = $1 AND status = ANY($2) ORDER BY created_at`, tripID, statuses))
}

type bookingChange struct {
	to          BookingStatus
	payBy       *time.Time
	cancelledBy *string
	reason      *string
}

// moveBooking changes status only if the booking is still in `from`, so two
// things happening at once (driver approves as the passenger cancels) can't both win.
func (s *store) moveBooking(ctx context.Context, q db.DBTX, id string, from BookingStatus, c bookingChange) (Booking, error) {
	stamp := map[BookingStatus]string{
		Approved: "decided_at", Declined: "decided_at", Confirmed: "paid_at",
		Released: "ended_at", Expired: "ended_at", Cancelled: "ended_at", Completed: "ended_at", NoShow: "ended_at",
	}[c.to]
	b, err := scanBooking(q.QueryRow(ctx, `
		UPDATE bookings SET status = $3, `+stamp+` = now(),
			pay_by = COALESCE($4, pay_by), cancelled_by = COALESCE($5, cancelled_by), cancel_reason = COALESCE($6, cancel_reason)
		WHERE id = $1 AND status = $2 RETURNING `+bookingCols,
		id, from, c.to, c.payBy, c.cancelledBy, c.reason))
	if db.IsNoRows(err) {
		return b, httpx.Conflict("this booking changed in the meantime; refresh and try again")
	}
	return b, err
}

// boardAttempts is how many wrong boarding codes the driver has entered.
func (s *store) boardAttempts(ctx context.Context, q db.DBTX, id string) (int, error) {
	var n int
	err := q.QueryRow(ctx, `SELECT board_attempts FROM bookings WHERE id = $1`, id).Scan(&n)
	return n, err
}

func (s *store) addBoardAttempt(ctx context.Context, q db.DBTX, id string) error {
	_, err := q.Exec(ctx, `UPDATE bookings SET board_attempts = board_attempts + 1 WHERE id = $1`, id)
	return err
}

func (s *store) markBoarded(ctx context.Context, q db.DBTX, id string) (Booking, error) {
	// Boarding wins over an earlier "didn't show": the passenger turned up after all.
	b, err := scanBooking(q.QueryRow(ctx, `UPDATE bookings SET boarded_at = now(), no_show_at = NULL
		WHERE id = $1 AND status = 'confirmed' AND boarded_at IS NULL RETURNING `+bookingCols, id))
	if db.IsNoRows(err) {
		return b, httpx.Conflict("this booking changed in the meantime; refresh and try again")
	}
	return b, err
}

func (s *store) markNoShow(ctx context.Context, q db.DBTX, id string) (Booking, error) {
	b, err := scanBooking(q.QueryRow(ctx, `UPDATE bookings SET no_show_at = now()
		WHERE id = $1 AND status = 'confirmed' AND boarded_at IS NULL RETURNING `+bookingCols, id))
	if db.IsNoRows(err) {
		return b, httpx.Conflict("this booking changed in the meantime; refresh and try again")
	}
	return b, err
}

func (s *store) setNoShowFee(ctx context.Context, q db.DBTX, id string, feeKobo int64, note *string) error {
	_, err := q.Exec(ctx, `UPDATE bookings SET no_show_fee_kobo = $2, cancel_reason = COALESCE($3, cancel_reason) WHERE id = $1`, id, feeKobo, note)
	return err
}

// overdueTrips lists trips the worker has to end: published ones nobody
// started within startGrace of departure, and ones in progress nobody
// completed within completeGrace of the last stop's planned time.
func (s *store) overdueTrips(ctx context.Context, startGrace, completeGrace time.Duration) (unstarted, unfinished []string, err error) {
	ids := func(sql string, grace time.Duration) ([]string, error) {
		rows, err := s.pool.Query(ctx, sql, time.Now().Add(-grace))
		if err != nil {
			return nil, err
		}
		return pgx.CollectRows(rows, pgx.RowTo[string])
	}
	if unstarted, err = ids(`SELECT id FROM trips WHERE status = 'published' AND departure_at < $1 ORDER BY departure_at LIMIT 50`, startGrace); err != nil {
		return nil, nil, err
	}
	unfinished, err = ids(`SELECT t.id FROM trips t
		WHERE t.status = 'in_progress'
		  AND t.departure_at + (SELECT max(minutes_after_start) FROM trip_stops WHERE trip_id = t.id) * interval '1 minute' < $1
		ORDER BY t.departure_at LIMIT 50`, completeGrace)
	return unstarted, unfinished, err
}

// passengerCard is what a driver sees of a passenger: short name, rating,
// and whether they chose to verify their identity.
func (s *store) passengerCard(ctx context.Context, id string) (name string, rating *float64, verified bool, err error) {
	var full string
	err = s.pool.QueryRow(ctx, `SELECT u.full_name, (SELECT avg(stars)::float8 FROM ratings WHERE to_user = u.id), u.id_verified_at IS NOT NULL
		FROM users u WHERE u.id = $1`, id).Scan(&full, &rating, &verified)
	name, _ = shortName(full)
	return
}

func (s *store) insertRating(ctx context.Context, bookingID, from, to string, stars int, comment string) error {
	_, err := s.pool.Exec(ctx, `INSERT INTO ratings (booking_id, from_user, to_user, stars, comment) VALUES ($1, $2, $3, $4, $5)`,
		bookingID, from, to, stars, comment)
	if db.IsUniqueViolation(err) {
		return httpx.Conflict("you've already rated this trip")
	}
	return err
}

// ---------- admin ----------

// AdminTrip is a trip with the numbers an admin scans for.
type AdminTrip struct {
	Trip
	DriverName      string  `json:"driver_name"`
	DriverPhone     *string `json:"driver_phone"`
	SeatsConfirmed  int     `json:"seats_confirmed"`
	PendingRequests int     `json:"pending_requests"`
	PaidKobo        int64   `json:"paid_kobo"` // confirmed + completed bookings, plus no-show fees
}

func (s *store) recentTrips(ctx context.Context, status string) ([]AdminTrip, error) {
	rows, err := s.pool.Query(ctx, `SELECT trips.id, driver_id, trips.status, approval, departure_at, seats_total, contribution_kobo,
			total_distance_m, notes, cancel_reason, u.full_name, u.phone,
			COALESCE((SELECT SUM(seats) FROM bookings b WHERE b.trip_id = trips.id AND b.status IN ('confirmed', 'completed', 'no_show')), 0),
			(SELECT count(*) FROM bookings b WHERE b.trip_id = trips.id AND b.status = 'pending'),
			COALESCE((SELECT SUM(CASE WHEN b.status = 'no_show' THEN b.no_show_fee_kobo ELSE b.amount_kobo END) FROM bookings b
				WHERE b.trip_id = trips.id AND b.status IN ('confirmed', 'completed', 'no_show')), 0)
		FROM trips JOIN users u ON u.id = trips.driver_id
		WHERE ($1 = '' OR trips.status = $1)
		ORDER BY departure_at DESC LIMIT 100`, status)
	if err != nil {
		return nil, err
	}
	trips, err := pgx.CollectRows(rows, func(row pgx.CollectableRow) (AdminTrip, error) {
		var t AdminTrip
		err := row.Scan(append(tripDest(&t.Trip), &t.DriverName, &t.DriverPhone, &t.SeatsConfirmed, &t.PendingRequests, &t.PaidKobo)...)
		return t, err
	})
	if err != nil {
		return nil, err
	}
	for i := range trips {
		if trips[i].Stops, err = s.stops(ctx, s.pool, trips[i].Trip); err != nil {
			return nil, err
		}
	}
	return trips, nil
}
