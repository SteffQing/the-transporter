package trip

import (
	"context"
	"log/slog"
	"math"
	"net/http"
	"strconv"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// Searches are kept for this long, then deleted.
const searchKeepDays = 90

// A place name longer than this is cut: it is a place, not a paragraph.
const maxPlaceName = 100

// recordSearch notes where a passenger looked and how many trips it found, for
// the Routes page. It stores places and days only: never who searched, how
// many seats, or when to the second. Best effort: a failure is logged and the
// search carries on.
func (s *Service) recordSearch(ctx context.Context, q SearchQuery, results int) {
	// A passenger who leaves mid-request still counts, and the insert is short.
	ctx, cancel := context.WithTimeout(context.WithoutCancel(ctx), 2*time.Second)
	defer cancel()
	round := func(v *float64) *float64 {
		if v == nil {
			return nil
		}
		r := math.Round(*v*100) / 100
		return &r
	}
	_, err := s.pool.Exec(ctx, `
		INSERT INTO route_searches (from_name, to_name, from_lat, from_lng, to_lat, to_lng, travel_date, searched_on, results)
		VALUES ($1, $2, $3::float8, $4::float8, $5::float8, $6::float8, $7::text::date, (now() AT TIME ZONE 'Africa/Lagos')::date, $8)`,
		clip(q.FromCity), clip(q.ToCity), round(q.FromLat), round(q.FromLng), round(q.ToLat), round(q.ToLng), q.Date, results)
	if err != nil {
		slog.Warn("search: could not record it", "err", err)
	}
}

func clip(name string) string {
	r := []rune(name)
	if len(r) > maxPlaceName {
		return string(r[:maxPlaceName])
	}
	return name
}

// PruneSearches deletes searches older than 90 days. It returns how many went.
func (s *Service) PruneSearches(ctx context.Context) (int64, error) {
	tag, err := s.pool.Exec(ctx, `
		DELETE FROM route_searches
		WHERE searched_on < (now() AT TIME ZONE 'Africa/Lagos')::date - $1::int`, searchKeepDays)
	return tag.RowsAffected(), err
}

// BusyRoute is one origin and destination as drivers published them.
type BusyRoute struct {
	From         string `json:"from"`
	To           string `json:"to"`
	Trips        int    `json:"trips"`         // published in the window, not cancelled
	Seats        int    `json:"seats"`         // seats on bookings made in the window and paid
	PaidBookings int    `json:"paid_bookings"` // those bookings
}

// UnmetSearch is a search that found no ride, with how often it happened.
type UnmetSearch struct {
	From       string `json:"from"`
	To         string `json:"to"`
	Times      int    `json:"times"`
	LatestDate string `json:"latest_date"` // the latest day anyone wanted to travel
}

type RoutesReport struct {
	Days    int           `json:"days"`
	Busiest []BusyRoute   `json:"busiest"`
	Unmet   []UnmetSearch `json:"unmet"`
	Totals  struct {
		Searches int `json:"searches"`
		NoRide   int `json:"no_ride"`
	} `json:"totals"`
}

// The window is the last N Lagos days, today included.
const windowStart = `((now() AT TIME ZONE 'Africa/Lagos')::date - ($1::int - 1))`

// AdminRoutes is the Routes page: the busiest routes and the searches that
// found nothing, over the last 7, 30 or 90 days.
func (s *Service) AdminRoutes(ctx context.Context, days int) (RoutesReport, error) {
	rep := RoutesReport{Days: days, Busiest: []BusyRoute{}, Unmet: []UnmetSearch{}}

	// A route is the trip's first and last stop, matched without regard to case.
	rows, err := s.pool.Query(ctx, `
		WITH since AS (SELECT (`+windowStart+`)::timestamp AT TIME ZONE 'Africa/Lagos' AS cutoff),
		ends AS (
			SELECT t.id, t.created_at, t.status,
				(SELECT COALESCE(NULLIF(btrim(name), ''), 'Unnamed place') FROM trip_stops WHERE trip_id = t.id ORDER BY seq ASC LIMIT 1) AS origin,
				(SELECT COALESCE(NULLIF(btrim(name), ''), 'Unnamed place') FROM trip_stops WHERE trip_id = t.id ORDER BY seq DESC LIMIT 1) AS dest
			FROM trips t, since
			WHERE t.created_at >= since.cutoff
			   OR EXISTS (SELECT 1 FROM bookings b WHERE b.trip_id = t.id AND b.created_at >= since.cutoff)
		),
		published AS (
			SELECT lower(e.origin) AS fk, lower(e.dest) AS tk, min(e.origin) AS f, min(e.dest) AS t, count(*) AS trips
			FROM ends e, since WHERE e.created_at >= since.cutoff AND e.status <> 'cancelled' AND e.origin IS NOT NULL AND e.dest IS NOT NULL
			GROUP BY 1, 2
		),
		booked AS (
			SELECT lower(e.origin) AS fk, lower(e.dest) AS tk, min(e.origin) AS f, min(e.dest) AS t, sum(b.seats) AS seats, count(*) AS n
			FROM bookings b JOIN ends e ON e.id = b.trip_id, since
			WHERE b.created_at >= since.cutoff AND b.status IN ('confirmed', 'completed', 'no_show') AND e.origin IS NOT NULL AND e.dest IS NOT NULL
			GROUP BY 1, 2
		)
		SELECT COALESCE(p.f, b.f), COALESCE(p.t, b.t), COALESCE(p.trips, 0), COALESCE(b.seats, 0), COALESCE(b.n, 0)
		FROM published p FULL JOIN booked b ON b.fk = p.fk AND b.tk = p.tk
		ORDER BY 4 DESC, 5 DESC, 3 DESC, 1, 2
		LIMIT 20`, days)
	if err != nil {
		return rep, err
	}
	for rows.Next() {
		var b BusyRoute
		if err := rows.Scan(&b.From, &b.To, &b.Trips, &b.Seats, &b.PaidBookings); err != nil {
			rows.Close()
			return rep, err
		}
		rep.Busiest = append(rep.Busiest, b)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return rep, err
	}

	// With no name, a place is told by its rounded coordinates.
	rows, err = s.pool.Query(ctx, `
		WITH found AS (
			SELECT CASE WHEN btrim(from_name) <> '' THEN btrim(from_name) ELSE 'Near ' || from_lat || ', ' || from_lng END AS f,
			       CASE WHEN btrim(to_name) <> '' THEN btrim(to_name) ELSE 'Near ' || to_lat || ', ' || to_lng END AS t,
			       travel_date
			FROM route_searches WHERE results = 0 AND searched_on >= `+windowStart+`
		)
		SELECT min(f), min(t), count(*), to_char(max(travel_date), 'YYYY-MM-DD')
		FROM found WHERE f IS NOT NULL AND t IS NOT NULL
		GROUP BY lower(f), lower(t)
		ORDER BY 3 DESC, 4 DESC, 1, 2
		LIMIT 20`, days)
	if err != nil {
		return rep, err
	}
	for rows.Next() {
		var u UnmetSearch
		if err := rows.Scan(&u.From, &u.To, &u.Times, &u.LatestDate); err != nil {
			rows.Close()
			return rep, err
		}
		rep.Unmet = append(rep.Unmet, u)
	}
	rows.Close()
	if err := rows.Err(); err != nil {
		return rep, err
	}

	err = s.pool.QueryRow(ctx, `
		SELECT count(*), count(*) FILTER (WHERE results = 0) FROM route_searches WHERE searched_on >= `+windowStart, days).
		Scan(&rep.Totals.Searches, &rep.Totals.NoRide)
	return rep, err
}

func (h *Handler) adminRoutes(w http.ResponseWriter, r *http.Request) error {
	days := 30
	if v := r.URL.Query().Get("days"); v != "" {
		n, err := strconv.Atoi(v)
		if err != nil || (n != 7 && n != 30 && n != 90) {
			return httpx.BadRequest("days must be 7, 30 or 90")
		}
		days = n
	}
	rep, err := h.svc.AdminRoutes(r.Context(), days)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, rep)
}
