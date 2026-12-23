package trip

import (
	"context"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/money"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/listing"
	"github.com/steffqing/the-transporter/backend/internal/restrict"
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
	var geo any
	if t.route != nil {
		g, err := t.route.geoJSON()
		if err != nil {
			return "", err
		}
		geo = g
	}
	err := tx.QueryRow(ctx, `INSERT INTO trips (driver_id, departure_at, seats_total, contribution_kobo, total_distance_m, notes, approval, route)
		VALUES ($1, $2, $3, $4, $5, $6, $7, CASE WHEN $8::text IS NULL THEN NULL ELSE ST_SetSRID(ST_GeomFromGeoJSON($8::text), 4326) END) RETURNING id`,
		t.DriverID, t.DepartureAt, t.SeatsTotal, t.ContributionKobo, t.TotalDistanceM, t.Notes, t.Approval, geo).Scan(&id)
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

// getTrip loads a trip, its route and its stops. forUpdate locks the trip row
// so seat counts can't change underneath us (used when approving bookings).
func (s *store) getTrip(ctx context.Context, q db.DBTX, id string, forUpdate bool) (Trip, error) {
	sql := `SELECT ` + tripCols + `, COALESCE(ST_AsGeoJSON(route), '') FROM trips WHERE id = $1`
	if forUpdate {
		sql += ` FOR UPDATE`
	}
	t, geo, err := scanTripRoute(q.QueryRow(ctx, sql, id))
	if db.IsNoRows(err) {
		return t, httpx.NotFound("trip not found")
	}
	if err != nil {
		return t, err
	}
	if geo != "" {
		if r, err := parseRouteGeoJSON(geo, t.TotalDistanceM); err == nil {
			t.route = r
		}
	}
	t.Stops, err = s.stops(ctx, q, t)
	return t, err
}

// scanTripRoute scans tripCols plus the trip's route as GeoJSON (empty when
// no route has been stored yet).
func scanTripRoute(row pgx.Row) (Trip, string, error) {
	var t Trip
	var geo string
	err := row.Scan(append(tripDest(&t), &geo)...)
	return t, geo, err
}

// saveRoute stores a trip's planned route and the stop distances along it.
func (s *store) saveRoute(ctx context.Context, tx pgx.Tx, tripID, geoJSON string, totalM int, stops []int) error {
	if _, err := tx.Exec(ctx, `UPDATE trips SET route = ST_SetSRID(ST_GeomFromGeoJSON($2), 4326), total_distance_m = $3 WHERE id = $1`,
		tripID, geoJSON, totalM); err != nil {
		return err
	}
	for seq, d := range stops {
		if _, err := tx.Exec(ctx, `UPDATE trip_stops SET distance_from_start_m = $3 WHERE trip_id = $1 AND seq = $2`,
			tripID, seq, d); err != nil {
			return err
		}
	}
	return nil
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

// searchCandidates loads published trips departing in [from, to) with their
// stops and stored route, except those of a suspended or blocked driver. The
// service matches the passenger's points along each trip's route.
func (s *store) searchCandidates(ctx context.Context, from, to time.Time) ([]Trip, error) {
	rows, err := s.pool.Query(ctx, `SELECT `+tripCols+`, COALESCE(ST_AsGeoJSON(route), '') FROM trips
		WHERE status = 'published' AND departure_at >= $1 AND departure_at < $2 AND `+restrict.MayDrive("trips.driver_id")+`
		ORDER BY departure_at`, from, to)
	if err != nil {
		return nil, err
	}
	trips, err := pgx.CollectRows(rows, func(row pgx.CollectableRow) (Trip, error) {
		t, geo, err := scanTripRoute(row)
		if err == nil && geo != "" {
			if r, perr := parseRouteGeoJSON(geo, t.TotalDistanceM); perr == nil {
				t.route = r
			}
		}
		return t, err
	})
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

// nearbyCandidates uses PostGIS to find published trips whose stored road
// geometry passes within radiusM of the passenger. Route-less legacy trips are
// included so the service can lazily plan their route before measuring distance.
func (s *store) nearbyCandidates(ctx context.Context, userID string, from, to time.Time, lat, lng float64, radiusM float64, limit int) ([]Trip, error) {
	rows, err := s.pool.Query(ctx,
		"SELECT "+tripCols+", COALESCE(ST_AsGeoJSON(route), '') FROM trips "+
			"WHERE status = 'published' AND driver_id <> $1 "+
			"AND departure_at >= $2 AND departure_at < $3 AND "+restrict.MayDrive("trips.driver_id")+" "+
			"AND (route IS NULL OR ST_DWithin(route::geography, "+
			"ST_SetSRID(ST_MakePoint($4, $5), 4326)::geography, $6)) "+
			"ORDER BY departure_at LIMIT $7",
		userID, from, to, lng, lat, radiusM, limit)
	if err != nil {
		return nil, err
	}
	trips, err := pgx.CollectRows(rows, func(row pgx.CollectableRow) (Trip, error) {
		t, geo, err := scanTripRoute(row)
		if err == nil && geo != "" {
			if r, perr := parseRouteGeoJSON(geo, t.TotalDistanceM); perr == nil {
				t.route = r
			}
		}
		return t, err
	})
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

func (s *store) heldSeats(ctx context.Context, q db.DBTX, tripID string) ([]held, error) {
	rows, err := q.Query(ctx, `SELECT board_m, alight_m, seats FROM bookings
		WHERE trip_id = $1 AND status IN ('approved', 'confirmed')`, tripID)
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (held, error) {
		var h held
		err := row.Scan(&h.boardM, &h.alightM, &h.seats)
		return h, err
	})
}

func (s *store) driverCard(ctx context.Context, driverID string) (DriverCard, error) {
	var c DriverCard
	var full string
	err := s.pool.QueryRow(ctx, `
		SELECT u.id, u.full_name, u.photo, u.id_verified_at IS NOT NULL,
			d.vehicle_verified_at IS NOT NULL AND d.licence_verified_at IS NOT NULL,
			d.vehicle_make, d.vehicle_model, d.vehicle_color, d.plate_number, d.vehicle_type,
			(SELECT avg(stars)::float8 FROM ratings WHERE to_user = u.id),
			(SELECT count(*) FROM trips WHERE driver_id = u.id AND status = 'completed')
		FROM users u JOIN drivers d ON d.user_id = u.id WHERE u.id = $1`, driverID).
		Scan(&c.UserID, &full, &c.Photo, &c.IDVerified, &c.VehicleChecked, &c.VehicleMake, &c.VehicleModel,
			&c.VehicleColor, &c.PlateNumber, &c.VehicleType, &c.Rating, &c.Trips)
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

const bookingCols = `id, trip_id, passenger_id, board_m, alight_m, board_name, alight_name, board_at, alight_at,
	board_lat, board_lng, alight_lat, alight_lng, seats, amount_kobo, status, pay_by, boarding_code, boarded_at,
	no_show_at, no_show_fee_kobo, cancel_fee_kobo, cancel_reason, created_at, rules_id`

func scanBooking(row pgx.Row) (Booking, error) {
	var b Booking
	err := row.Scan(&b.ID, &b.TripID, &b.PassengerID, &b.BoardM, &b.AlightM, &b.BoardName, &b.AlightName,
		&b.BoardAt, &b.AlightAt, &b.BoardLat, &b.BoardLng, &b.AlightLat, &b.AlightLng, &b.Seats, &b.AmountKobo,
		&b.Status, &b.PayBy, &b.BoardingCode, &b.BoardedAt, &b.NoShowAt, &b.NoShowFeeKobo, &b.CancelFeeKobo, &b.CancelReason, &b.CreatedAt, &b.RulesID)
	return b, err
}

func collectBookings(rows pgx.Rows, err error) ([]Booking, error) {
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (Booking, error) { return scanBooking(row) })
}

// insertBooking also stamps the booking with the newest version of the rules:
// every split for it later, whatever is saved in between, uses that one.
func (s *store) insertBooking(ctx context.Context, q db.DBTX, b Booking) (Booking, error) {
	if b.Status == "" {
		b.Status = Pending
	}
	out, err := scanBooking(q.QueryRow(ctx, `
		INSERT INTO bookings (trip_id, passenger_id, board_m, alight_m, board_name, alight_name, board_at, alight_at,
			board_lat, board_lng, alight_lat, alight_lng, seats, amount_kobo, boarding_code, status, pay_by, decided_at, rules_id)
		VALUES ($1, $2, $3, $4, $5, $6, $7, $8, $9, $10, $11, $12, $13, $14, $15, $16, $17,
			CASE WHEN $16 = 'approved' THEN now() END,
			(SELECT id FROM fare_rules ORDER BY id DESC LIMIT 1)) RETURNING `+bookingCols,
		b.TripID, b.PassengerID, b.BoardM, b.AlightM, b.BoardName, b.AlightName, b.BoardAt, b.AlightAt,
		b.BoardLat, b.BoardLng, b.AlightLat, b.AlightLng, b.Seats, b.AmountKobo, b.BoardingCode, b.Status, b.PayBy))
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

func (s *store) setCancelFee(ctx context.Context, q db.DBTX, id string, feeKobo int64) error {
	_, err := q.Exec(ctx, `UPDATE bookings SET cancel_fee_kobo = $2 WHERE id = $1`, id, feeKobo)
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

// cancelRefund is what a booking's passenger would get back if we cancelled it now.
func (s *store) cancelRefund(ctx context.Context, q db.DBTX, bookingID string) (int64, error) {
	var kobo int64
	err := q.QueryRow(ctx, `SELECT `+money.RefundIfCancelled+` FROM bookings b WHERE b.id = $1`, bookingID).Scan(&kobo)
	return kobo, err
}

// refund is everything coming back to a passenger for one booking.
type refund struct {
	kobo   int64
	status string // ready, requested, queued, sent or failed (needs_account on rows from before withdrawals)
}

// refundsFor sums the refund transfers of each booking and summarises where
// they are: the least finished status wins, so a booking with one refund sent
// and another stuck shows as stuck. A transfer the bank accepted but hasn't
// finished ("pending") counts as queued. Bookings with no refund are absent.
//
// The ids go in as text and are cast inside, because pgx can't encode a
// []string as uuid[].
func (s *store) refundsFor(ctx context.Context, bookingIDs []string) (map[string]refund, error) {
	out := map[string]refund{}
	if len(bookingIDs) == 0 {
		return out, nil
	}
	rows, err := s.pool.Query(ctx, `
		SELECT booking_id, SUM(amount_kobo)::bigint,
			CASE WHEN bool_or(status = 'failed') THEN 'failed'
			     WHEN bool_or(status = 'needs_account') THEN 'needs_account'
			     WHEN bool_or(status = 'ready') THEN 'ready'
			     WHEN bool_or(status = 'requested') THEN 'requested'
			     WHEN bool_or(status IN ('queued', 'pending')) THEN 'queued'
			     ELSE 'sent' END
		FROM transfers
		WHERE kind = 'refund' AND booking_id IN (SELECT unnest($1::text[])::uuid)
		GROUP BY booking_id`, bookingIDs)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	for rows.Next() {
		var id string
		var r refund
		if err := rows.Scan(&id, &r.kobo, &r.status); err != nil {
			return nil, err
		}
		out[id] = r
	}
	return out, rows.Err()
}

// ratingsGiven is the stars fromUser gave on each of the bookings, by booking id.
func (s *store) ratingsGiven(ctx context.Context, fromUser string, bookingIDs []string) (map[string]int, error) {
	out := map[string]int{}
	if len(bookingIDs) == 0 {
		return out, nil
	}
	rows, err := s.pool.Query(ctx, `SELECT booking_id, stars FROM ratings
		WHERE from_user = $1 AND booking_id IN (SELECT unnest($2::text[])::uuid)`, fromUser, bookingIDs)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	for rows.Next() {
		var id string
		var stars int
		if err := rows.Scan(&id, &stars); err != nil {
			return nil, err
		}
		out[id] = stars
	}
	return out, rows.Err()
}

// ---------- admin ----------

// AdminTrip is a trip with the numbers an admin scans for.
type AdminTrip struct {
	Trip
	DriverName      string  `json:"driver_name"`
	DriverPhone     *string `json:"driver_phone"`
	SeatsConfirmed  int     `json:"seats_confirmed"`
	PendingRequests int     `json:"pending_requests"`
	PaidKobo        int64   `json:"paid_kobo"` // confirmed + completed bookings, plus no-show and late-cancellation fees
}

// adminTrips is one page of trips, latest departure first. Upcoming ones are
// the other way round: the next to leave is on top. A search looks at places on
// the way, the driver and the plate.
func (s *store) adminTrips(ctx context.Context, q listing.Query) ([]AdminTrip, *string, error) {
	order, past := "DESC", "<"
	if q.Filter == string(Published) {
		order, past = "ASC", ">"
	}
	rows, err := s.pool.Query(ctx, `SELECT trips.id, driver_id, trips.status, approval, departure_at, seats_total, contribution_kobo,
			total_distance_m, notes, cancel_reason, u.full_name, u.phone,
			COALESCE((SELECT SUM(seats) FROM bookings b WHERE b.trip_id = trips.id AND b.status IN ('confirmed', 'completed', 'no_show')), 0),
			(SELECT count(*) FROM bookings b WHERE b.trip_id = trips.id AND b.status = 'pending'),
			COALESCE((SELECT SUM(CASE b.status WHEN 'no_show' THEN b.no_show_fee_kobo WHEN 'cancelled' THEN b.cancel_fee_kobo ELSE b.amount_kobo END) FROM bookings b
				WHERE b.trip_id = trips.id AND b.status IN ('confirmed', 'completed', 'no_show', 'cancelled')), 0)
		FROM trips JOIN users u ON u.id = trips.driver_id LEFT JOIN drivers d ON d.user_id = u.id
		WHERE ($4 = '' OR trips.status = $4)
			AND ($1 = '' OR `+listing.Person+` OR EXISTS (SELECT 1 FROM trip_stops ts WHERE ts.trip_id = trips.id
				AND (ts.name ILIKE '%' || $1 || '%' OR ts.area ILIKE '%' || $1 || '%' OR ts.city ILIKE '%' || $1 || '%')))
			AND ($5::timestamptz IS NULL OR (departure_at, trips.id) `+past+` ($5, NULLIF($6, '')::uuid))
		ORDER BY departure_at `+order+`, trips.id `+order+` LIMIT $7`,
		listing.Escape(q.Q), listing.Phone(q.Q), listing.Plate(q.Q), q.Filter, q.After.Time(), q.After.ID, listing.PageSize+1)
	if err != nil {
		return nil, nil, err
	}
	trips, err := pgx.CollectRows(rows, func(row pgx.CollectableRow) (AdminTrip, error) {
		var t AdminTrip
		err := row.Scan(append(tripDest(&t.Trip), &t.DriverName, &t.DriverPhone, &t.SeatsConfirmed, &t.PendingRequests, &t.PaidKobo)...)
		return t, err
	})
	if err != nil {
		return nil, nil, err
	}
	trips, next := listing.Cut(trips, func(t AdminTrip) listing.Cursor { return listing.Cursor{At: t.DepartureAt, ID: t.ID} })
	for i := range trips {
		if trips[i].Stops, err = s.stops(ctx, s.pool, trips[i].Trip); err != nil {
			return nil, nil, err
		}
	}
	return trips, next, nil
}
