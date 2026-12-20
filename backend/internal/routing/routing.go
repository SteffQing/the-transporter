// Package routing answers "how do I drive from A to B?": it snaps both ends
// to the nearest highway/expressway (Overpass over OpenStreetMap) and asks
// the routing provider for the road route.
//
// OpenRouteService is used while ORS_API_KEY is set and ROUTING_BASE_URL is
// empty. Setting ROUTING_BASE_URL switches to a self-hosted OSRM with the
// same API.
package routing

import (
	"context"
	"errors"
	"fmt"
	"math"
	"net/http"
	"strings"
	"sync"
	"time"
)

const userAgent = "Transporter/0.1 (+https://transporter.robin-syndicate.xyz)"

// ORSBaseURL is the HeiGIT OpenRouteService endpoint (the old
// api.openrouteservice.org host was retired in November 2026 and returns 410).
const ORSBaseURL = "https://api.heigit.org/openrouteservice"

// ErrNotConfigured is returned when neither ORS_API_KEY nor ROUTING_BASE_URL is set.
var ErrNotConfigured = errors.New("routing isn't set up yet")

type Point struct {
	Lat float64 `json:"lat"`
	Lng float64 `json:"lng"`
}

// Stand is a point snapped onto the nearest highway: where the rider waits.
type Stand struct {
	Lat       float64 `json:"lat"`
	Lng       float64 `json:"lng"`
	Highway   string  `json:"highway,omitempty"` // road name when OSM has one
	Ref       string  `json:"ref,omitempty"`     // road number, e.g. "A2"
	DistanceM int     `json:"distance_m"`        // from the original point
}

type Route struct {
	DistanceM int     `json:"distance_m"`
	DurationS int     `json:"duration_s"`
	Geometry  []Point `json:"geometry"`
}

// Router is the road routing provider.
type Router interface {
	Route(ctx context.Context, fromLat, fromLng, toLat, toLng float64) (Route, error)
}

// Snapper finds the nearest highway point to a coordinate.
type Snapper interface {
	Nearest(ctx context.Context, lat, lng float64) (Stand, bool)
}

// NewRouter picks the provider: ROUTING_BASE_URL (self-hosted OSRM) wins over
// OpenRouteService. Returns nil when neither is configured.
// NewRouterWithProvider selects a routing engine independently of map and places providers.
func NewRouterWithProvider(provider, googleAPIKey, orsAPIKey, routingBaseURL string, client *http.Client) Router {
	if client == nil {
		client = &http.Client{Timeout: 20 * time.Second}
	}
	switch strings.ToLower(strings.TrimSpace(provider)) {
	case "google":
		if strings.TrimSpace(googleAPIKey) == "" {
			return nil
		}
		return NewGoogleRoutes(googleAPIKey, client)
	case "osrm":
		if strings.TrimSpace(routingBaseURL) == "" {
			return nil
		}
		return &OSRM{BaseURL: strings.TrimRight(strings.TrimSpace(routingBaseURL), "/"), Client: client}
	case "ors", "openrouteservice", "":
		if strings.TrimSpace(orsAPIKey) == "" {
			return nil
		}
		return &ORS{APIKey: strings.TrimSpace(orsAPIKey), BaseURL: ORSBaseURL, Client: client}
	default:
		return nil
	}
}/ Package routing answers "how do I drive from A to B?": it snaps both ends
// to the nearest highway/expressway (Overpass over OpenStreetMap) and asks
// the routing provider for the road route.
//
// OpenRouteService is used while ORS_API_KEY is set and ROUTING_BASE_URL is
// empty. Setting ROUTING_BASE_URL switches to a self-hosted OSRM with the
// same API.
package routing

import (
	"context"
	"errors"
	"fmt"
	"math"
	"net/http"
	"strings"
	"sync"
	"time"
)

const userAgent = "Transporter/0.1 (+https://transporter.robin-syndicate.xyz)"

// ORSBaseURL is the HeiGIT OpenRouteService endpoint (the old
// api.openrouteservice.org host was retired in November 2026 and returns 410).
const ORSBaseURL = "https://api.heigit.org/openrouteservice"

// ErrNotConfigured is returned when neither ORS_API_KEY nor ROUTING_BASE_URL is set.
var ErrNotConfigured = errors.New("routing isn't set up yet")

type Point struct {
	Lat float64 `json:"lat"`
	Lng float64 `json:"lng"`
}

// Stand is a point snapped onto the nearest highway: where the rider waits.
type Stand struct {
	Lat       float64 `json:"lat"`
	Lng       float64 `json:"lng"`
	Highway   string  `json:"highway,omitempty"` // road name when OSM has one
	Ref       string  `json:"ref,omitempty"`     // road number, e.g. "A2"
	DistanceM int     `json:"distance_m"`        // from the original point
}

type Route struct {
	DistanceM int     `json:"distance_m"`
	DurationS int     `json:"duration_s"`
	Geometry  []Point `json:"geometry"`
}

// Router is the road routing provider.
type Router interface {
	Route(ctx context.Context, fromLat, fromLng, toLat, toLng float64) (Route, error)
}

// Snapper finds the nearest highway point to a coordinate.
type Snapper interface {
	Nearest(ctx context.Context, lat, lng float64) (Stand, bool)
}

// NewRouter picks the provider: ROUTING_BASE_URL (self-hosted OSRM) wins over
// OpenRouteService. Returns nil when neither is configured.
// NewRouterWithProvider selects a routing engine independently of map and places providers.
func NewRouterWithProvider(provider, googleAPIKey, orsAPIKey, routingBaseURL string, client *http.Client) Router {
	if client == nil { client = &http.Client{Timeout: 20 * time.Second} }
	switch strings.ToLower(strings.TrimSpace(provider)) {
	case "google":
		if strings.TrimSpace(googleAPIKey) == "" { return nil }
		return NewGoogleRoutes(googleAPIKey, client)
	case "ors", "openrouteservice", "osrm", "":
		return NewRouter(orsAPIKey, routingBaseURL, client)
	default:
		return nil
	}
}

func NewRouter(orsAPIKey, routingBaseURL string, client *http.Client) Router {
	if client == nil {
		client = &http.Client{Timeout: 20 * time.Second}
	}
	if u := strings.TrimSpace(routingBaseURL); u != "" {
		return &OSRM{BaseURL: strings.TrimRight(u, "/"), Client: client}
	}
	if k := strings.TrimSpace(orsAPIKey); k != "" {
		return &ORS{APIKey: k, BaseURL: ORSBaseURL, Client: client}
	}
	return nil
}

// Result is the route plus the highway stand points at both ends.
type Result struct {
	DistanceM int     `json:"distance_m"`
	DurationS int     `json:"duration_s"`
	Geometry  []Point `json:"geometry"`
	From      Stand   `json:"from"`
	To        Stand   `json:"to"`
}

type Service struct {
	router  Router
	snapper Snapper
	mu      sync.Mutex
	cache   map[string]Stand // nearest-highway lookups keyed by rounded coordinates
}

func NewService(router Router, snapper Snapper) *Service {
	return &Service{router: router, snapper: snapper, cache: map[string]Stand{}}
}

// Route snaps both ends to the nearest highway (falling back to the raw
// coordinates when no highway is found) and gets the road route between them.
func (s *Service) Route(ctx context.Context, fromLat, fromLng, toLat, toLng float64) (Result, error) {
	if s.router == nil {
		return Result{}, ErrNotConfigured
	}
	var from, to Stand
	var wg sync.WaitGroup
	wg.Add(2)
	go func() {
		defer wg.Done()
		from = s.snap(ctx, fromLat, fromLng)
	}()
	go func() {
		defer wg.Done()
		to = s.snap(ctx, toLat, toLng)
	}()
	wg.Wait()
	route, err := s.router.Route(ctx, from.Lat, from.Lng, to.Lat, to.Lng)
	if err != nil {
		return Result{}, err
	}
	return Result{
		DistanceM: route.DistanceM, DurationS: route.DurationS, Geometry: route.Geometry,
		From: from, To: to,
	}, nil
}

func (s *Service) snap(ctx context.Context, lat, lng float64) Stand {
	raw := Stand{Lat: lat, Lng: lng}
	if s.snapper == nil {
		return raw
	}
	key := fmt.Sprintf("%.4f,%.4f", lat, lng)
	s.mu.Lock()
	if hit, ok := s.cache[key]; ok {
		s.mu.Unlock()
		return hit
	}
	s.mu.Unlock()
	hit, ok := s.snapper.Nearest(ctx, lat, lng)
	if !ok || (hit.Lat == 0 && hit.Lng == 0) {
		return raw
	}
	s.mu.Lock()
	s.cache[key] = hit
	s.mu.Unlock()
	return hit
}

func haversineM(lat1, lng1, lat2, lng2 float64) float64 {
	const earthR = 6_371_000.0
	rad := math.Pi / 180
	dLat := (lat2 - lat1) * rad
	dLng := (lng2 - lng1) * rad
	h := math.Sin(dLat/2)*math.Sin(dLat/2) +
		math.Cos(lat1*rad)*math.Cos(lat2*rad)*math.Sin(dLng/2)*math.Sin(dLng/2)
	return 2 * earthR * math.Asin(math.Sqrt(h))
}
