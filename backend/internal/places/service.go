// Package places manages the curated pickup/drop-off points and the road
// distances between them. Trips can only stop at these points.
package places

import (
	"context"
	"math"
)

type Service struct {
	Store *Store
}

func NewService(store *Store) *Service { return &Service{Store: store} }

// Distance returns the road distance between two points: the stored value
// if one was loaded, otherwise an estimate (straight line x 1.3, since roads
// wind, at an average 40 km/h).
func (s *Service) Distance(ctx context.Context, a, b Point) (Distance, error) {
	d, ok, err := s.Store.Route(ctx, a.ID, b.ID)
	if err != nil || ok {
		return d, err
	}
	m := HaversineM(a.Lat, a.Lng, b.Lat, b.Lng) * 1.3
	return Distance{FromPointID: a.ID, ToPointID: b.ID, DistanceM: int(m), DurationS: int(m / (40_000.0 / 3600))}, nil
}

// HaversineM is the great-circle distance in metres.
func HaversineM(lat1, lng1, lat2, lng2 float64) float64 {
	const earthR = 6_371_000.0
	rad := math.Pi / 180
	dLat := (lat2 - lat1) * rad
	dLng := (lng2 - lng1) * rad
	h := math.Sin(dLat/2)*math.Sin(dLat/2) +
		math.Cos(lat1*rad)*math.Cos(lat2*rad)*math.Sin(dLng/2)*math.Sin(dLng/2)
	return 2 * earthR * math.Asin(math.Sqrt(h))
}
