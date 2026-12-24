package trip

import (
	"context"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
)

// The database is a round trip away (about 150 ms from Nigeria to Frankfurt),
// so lists load what each row needs in one query for all rows, never one
// query per row.

// fillStops loads the stops of every trip in one query.
func (s *store) fillStops(ctx context.Context, q db.DBTX, trips []*Trip) error {
	if len(trips) == 0 {
		return nil
	}
	ids := make([]string, len(trips))
	byID := make(map[string][]*Trip, len(trips))
	for i, t := range trips {
		ids[i] = t.ID
		t.Stops = []Stop{} // an empty list, as before, never null
		byID[t.ID] = append(byID[t.ID], t)
	}
	rows, err := q.Query(ctx, `SELECT trip_id, seq, name, area, city, ST_Y(location::geometry), ST_X(location::geometry),
			minutes_after_start, distance_from_start_m
		FROM trip_stops WHERE trip_id = ANY($1::uuid[]) ORDER BY trip_id, seq`, ids)
	if err != nil {
		return err
	}
	defer rows.Close()
	for rows.Next() {
		var tripID string
		var st Stop
		if err := rows.Scan(&tripID, &st.Seq, &st.Name, &st.Area, &st.City, &st.Lat, &st.Lng, &st.MinutesAfterStart, &st.DistanceFromStart); err != nil {
			return err
		}
		for _, t := range byID[tripID] {
			st.At = t.DepartureAt.Add(time.Duration(st.MinutesAfterStart) * time.Minute)
			t.Stops = append(t.Stops, st)
		}
	}
	return rows.Err()
}

func tripPtrs(trips []Trip) []*Trip {
	out := make([]*Trip, len(trips))
	for i := range trips {
		out[i] = &trips[i]
	}
	return out
}

// tripsByID loads trips with their routes and stops, two queries in all.
// Trips that don't exist are left out of the map.
func (s *store) tripsByID(ctx context.Context, ids []string) (map[string]Trip, error) {
	out := map[string]Trip{}
	if len(ids) == 0 {
		return out, nil
	}
	rows, err := s.pool.Query(ctx, `SELECT `+tripCols+`, COALESCE(ST_AsGeoJSON(route), '') FROM trips WHERE id = ANY($1::uuid[])`, unique(ids))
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
	if err := s.fillStops(ctx, s.pool, tripPtrs(trips)); err != nil {
		return nil, err
	}
	for _, t := range trips {
		out[t.ID] = t
	}
	return out, nil
}

// driverCards is driverCard for many drivers in one query.
func (s *store) driverCards(ctx context.Context, ids []string) (map[string]DriverCard, error) {
	out := map[string]DriverCard{}
	if len(ids) == 0 {
		return out, nil
	}
	rows, err := s.pool.Query(ctx, `
		SELECT u.id, u.full_name, u.photo, u.id_verified_at IS NOT NULL,
			d.vehicle_verified_at IS NOT NULL AND d.licence_verified_at IS NOT NULL,
			d.vehicle_make, d.vehicle_model, d.vehicle_color, d.plate_number, d.vehicle_type,
			(SELECT avg(stars)::float8 FROM ratings WHERE to_user = u.id),
			(SELECT count(*) FROM trips WHERE driver_id = u.id AND status = 'completed')
		FROM users u JOIN drivers d ON d.user_id = u.id WHERE u.id = ANY($1::uuid[])`, unique(ids))
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	for rows.Next() {
		var c DriverCard
		var full string
		if err := rows.Scan(&c.UserID, &full, &c.Photo, &c.IDVerified, &c.VehicleChecked, &c.VehicleMake, &c.VehicleModel,
			&c.VehicleColor, &c.PlateNumber, &c.VehicleType, &c.Rating, &c.Trips); err != nil {
			return nil, err
		}
		c.Name, c.Initials = shortName(full)
		out[c.UserID] = c
	}
	return out, rows.Err()
}

// passengerCardRow is what a driver sees of one passenger.
type passengerCardRow struct {
	name     string
	rating   *float64
	verified bool
}

// passengerCards is passengerCard for many passengers in one query.
func (s *store) passengerCards(ctx context.Context, ids []string) (map[string]passengerCardRow, error) {
	out := map[string]passengerCardRow{}
	if len(ids) == 0 {
		return out, nil
	}
	rows, err := s.pool.Query(ctx, `SELECT u.id, u.full_name, (SELECT avg(stars)::float8 FROM ratings WHERE to_user = u.id), u.id_verified_at IS NOT NULL
		FROM users u WHERE u.id = ANY($1::uuid[])`, unique(ids))
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	for rows.Next() {
		var id, full string
		var c passengerCardRow
		if err := rows.Scan(&id, &full, &c.rating, &c.verified); err != nil {
			return nil, err
		}
		c.name, _ = shortName(full)
		out[id] = c
	}
	return out, rows.Err()
}

// seatCounts is, per trip, the requests waiting and the seats paid for.
type seatCount struct{ pending, confirmed int }

func (s *store) seatCounts(ctx context.Context, tripIDs []string) (map[string]seatCount, error) {
	out := map[string]seatCount{}
	if len(tripIDs) == 0 {
		return out, nil
	}
	rows, err := s.pool.Query(ctx, `SELECT trip_id,
			count(*) FILTER (WHERE status = 'pending'),
			COALESCE(SUM(seats) FILTER (WHERE status = 'confirmed'), 0)
		FROM bookings WHERE trip_id = ANY($1::uuid[]) AND status IN ('pending', 'confirmed') GROUP BY trip_id`, tripIDs)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	for rows.Next() {
		var id string
		var c seatCount
		if err := rows.Scan(&id, &c.pending, &c.confirmed); err != nil {
			return nil, err
		}
		out[id] = c
	}
	return out, rows.Err()
}

func unique(ids []string) []string {
	seen := make(map[string]bool, len(ids))
	out := make([]string, 0, len(ids))
	for _, id := range ids {
		if !seen[id] {
			seen[id] = true
			out = append(out, id)
		}
	}
	return out
}

// heldSeatsFor is heldSeats for many trips in one query.
func (s *store) heldSeatsFor(ctx context.Context, tripIDs []string) (map[string][]held, error) {
	out := map[string][]held{}
	if len(tripIDs) == 0 {
		return out, nil
	}
	rows, err := s.pool.Query(ctx, `SELECT trip_id, board_m, alight_m, seats FROM bookings
		WHERE trip_id = ANY($1::uuid[]) AND status IN ('approved', 'confirmed')`, tripIDs)
	if err != nil {
		return nil, err
	}
	defer rows.Close()
	for rows.Next() {
		var id string
		var h held
		if err := rows.Scan(&id, &h.boardM, &h.alightM, &h.seats); err != nil {
			return nil, err
		}
		out[id] = append(out[id], h)
	}
	return out, rows.Err()
}

// seatsAndCards loads, for a list of candidate trips, the seats held on each
// and each driver's card: two queries however many trips there are.
func (s *store) seatsAndCards(ctx context.Context, trips []Trip) (map[string][]held, map[string]DriverCard, error) {
	ids := make([]string, len(trips))
	drivers := make([]string, len(trips))
	for i, t := range trips {
		ids[i], drivers[i] = t.ID, t.DriverID
	}
	holds, err := s.heldSeatsFor(ctx, ids)
	if err != nil {
		return nil, nil, err
	}
	cards, err := s.driverCards(ctx, drivers)
	return holds, cards, err
}
