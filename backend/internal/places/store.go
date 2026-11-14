package places

import (
	"context"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

type Point struct {
	ID     int64   `json:"id"`
	Name   string  `json:"name"`
	Area   string  `json:"area"`
	City   string  `json:"city"`
	Lat    float64 `json:"lat"`
	Lng    float64 `json:"lng"`
	Active bool    `json:"active"`
}

// Distance is a road distance between two points, computed offline.
type Distance struct {
	FromPointID int64 `json:"from_point_id"`
	ToPointID   int64 `json:"to_point_id"`
	DistanceM   int   `json:"distance_m"`
	DurationS   int   `json:"duration_s"`
}

type Store struct{ pool *pgxpool.Pool }

func NewStore(pool *pgxpool.Pool) *Store { return &Store{pool} }

const pointCols = `id, name, area, city, ST_Y(location::geometry), ST_X(location::geometry), active`

func scanPoints(rows pgx.Rows) ([]Point, error) {
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (Point, error) {
		var p Point
		err := row.Scan(&p.ID, &p.Name, &p.Area, &p.City, &p.Lat, &p.Lng, &p.Active)
		return p, err
	})
}

// List returns points, optionally filtered by city. Admins also see inactive ones.
func (s *Store) List(ctx context.Context, city string, includeInactive bool) ([]Point, error) {
	rows, err := s.pool.Query(ctx, `SELECT `+pointCols+` FROM pickup_points
		WHERE ($1 = '' OR city ILIKE $1) AND (active OR $2)
		ORDER BY city, name`, city, includeInactive)
	if err != nil {
		return nil, err
	}
	return scanPoints(rows)
}

// Nearby returns the closest active points to a location.
func (s *Store) Nearby(ctx context.Context, lat, lng float64, limit int) ([]Point, error) {
	rows, err := s.pool.Query(ctx, `SELECT `+pointCols+` FROM pickup_points
		WHERE active
		ORDER BY location <-> ST_SetSRID(ST_MakePoint($2, $1), 4326)::geography
		LIMIT $3`, lat, lng, limit)
	if err != nil {
		return nil, err
	}
	return scanPoints(rows)
}

func (s *Store) Get(ctx context.Context, id int64) (Point, error) {
	rows, err := s.pool.Query(ctx, `SELECT `+pointCols+` FROM pickup_points WHERE id = $1`, id)
	if err != nil {
		return Point{}, err
	}
	pts, err := scanPoints(rows)
	if err != nil {
		return Point{}, err
	}
	if len(pts) == 0 {
		return Point{}, httpx.NotFound("pickup point not found")
	}
	return pts[0], nil
}

func (s *Store) Create(ctx context.Context, p Point) (Point, error) {
	err := s.pool.QueryRow(ctx, `
		INSERT INTO pickup_points (name, area, city, location, active)
		VALUES ($1, $2, $3, ST_SetSRID(ST_MakePoint($5, $4), 4326)::geography, $6)
		RETURNING id`, p.Name, p.Area, p.City, p.Lat, p.Lng, p.Active).Scan(&p.ID)
	return p, err
}

func (s *Store) Update(ctx context.Context, p Point) error {
	tag, err := s.pool.Exec(ctx, `
		UPDATE pickup_points SET name = $2, area = $3, city = $4,
			location = ST_SetSRID(ST_MakePoint($6, $5), 4326)::geography, active = $7
		WHERE id = $1`, p.ID, p.Name, p.Area, p.City, p.Lat, p.Lng, p.Active)
	if err == nil && tag.RowsAffected() == 0 {
		return httpx.NotFound("pickup point not found")
	}
	return err
}

// Route returns the stored road distance, or ok=false if none was loaded.
func (s *Store) Route(ctx context.Context, from, to int64) (d Distance, ok bool, err error) {
	d = Distance{FromPointID: from, ToPointID: to}
	err = s.pool.QueryRow(ctx, `SELECT distance_m, duration_s FROM point_distances
		WHERE from_point_id = $1 AND to_point_id = $2`, from, to).Scan(&d.DistanceM, &d.DurationS)
	if db.IsNoRows(err) {
		return d, false, nil
	}
	return d, err == nil, err
}

func (s *Store) UpsertDistances(ctx context.Context, ds []Distance) error {
	return db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		for _, d := range ds {
			_, err := tx.Exec(ctx, `
				INSERT INTO point_distances (from_point_id, to_point_id, distance_m, duration_s)
				VALUES ($1, $2, $3, $4)
				ON CONFLICT (from_point_id, to_point_id)
				DO UPDATE SET distance_m = EXCLUDED.distance_m, duration_s = EXCLUDED.duration_s, updated_at = now()`,
				d.FromPointID, d.ToPointID, d.DistanceM, d.DurationS)
			if err != nil {
				return err
			}
		}
		return nil
	})
}
