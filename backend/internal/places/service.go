// Package places manages the curated pickup/drop-off points, the road
// distances between them, and fare quotes.
package places

import (
	"context"
	"math"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/pricing"
)

type Service struct {
	Store *Store
	rates pricing.Rates
}

func NewService(store *Store, rates pricing.Rates) *Service {
	return &Service{Store: store, rates: rates}
}

// Quote prices a trip between two active points.
func (s *Service) Quote(ctx context.Context, from, to int64, seats int) (pricing.Quote, error) {
	if from == to {
		return pricing.Quote{}, httpx.BadRequest("pickup and drop-off must be different")
	}
	if seats < 1 || seats > 4 {
		return pricing.Quote{}, httpx.BadRequest("seats must be between 1 and 4")
	}
	a, err := s.Store.Get(ctx, from)
	if err != nil {
		return pricing.Quote{}, err
	}
	b, err := s.Store.Get(ctx, to)
	if err != nil {
		return pricing.Quote{}, err
	}
	if !a.Active || !b.Active {
		return pricing.Quote{}, httpx.BadRequest("one of these points is not available")
	}

	route, ok, err := s.Store.Route(ctx, from, to)
	if err != nil {
		return pricing.Quote{}, err
	}
	if !ok {
		route = estimateRoute(a, b)
	}
	return pricing.Quote{
		FareKobo:  s.rates.Fare(route.DistanceM, seats),
		DistanceM: route.DistanceM,
		DurationS: route.DurationS,
		Seats:     seats,
		Estimated: !ok,
	}, nil
}

// estimateRoute is the fallback when no road distance was loaded: straight
// line x 1.3 (roads wind), at an average 25 km/h in town.
func estimateRoute(a, b Point) Distance {
	m := HaversineM(a.Lat, a.Lng, b.Lat, b.Lng) * 1.3
	return Distance{
		FromPointID: a.ID,
		ToPointID:   b.ID,
		DistanceM:   int(m),
		DurationS:   int(m / (25_000.0 / 3600)),
	}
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
