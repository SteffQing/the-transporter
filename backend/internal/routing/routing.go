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
	"crypto/sha256"
	"encoding/hex"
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
	ID        string `json:"id,omitempty"`
	Provider  string `json:"provider,omitempty"` // who planned it: "google", "ors", "osrm"
	DistanceM int    `json:"distance_m"`
	DurationS int    `json:"duration_s"`
	// Via names the main roads, e.g. "A2 and Lokoja-Abuja Road"; empty when the provider gave none.
	Via string `json:"via,omitempty"`
	// TrafficDelayS is the extra time today's traffic adds. Only Google knows it;
	// nil (left out) when the route came from a fallback without traffic.
	TrafficDelayS *int     `json:"traffic_delay_s,omitempty"`
	roads         []string // main roads in driving order, for telling alternatives apart
	Geometry      []Point  `json:"geometry"`
}

// Router is the road routing provider.
// RouteID fingerprints a provider's route geometry. Publishing recalculates
// alternatives and matches this ID, so a driver cannot accidentally publish a
// different route if provider ordering changes between preview and submit.
func RouteID(route Route) string {
	h := sha256.New()
	for _, point := range route.Geometry {
		fmt.Fprintf(h, "%.6f,%.6f;", point.Lat, point.Lng)
	}
	return hex.EncodeToString(h.Sum(nil))[:24]
}

type Router interface {
	Route(ctx context.Context, fromLat, fromLng, toLat, toLng float64) (Route, error)
}

// AlternativeRouter returns multiple valid driving routes in preference order.
type AlternativeRouter interface {
	Routes(ctx context.Context, fromLat, fromLng, toLat, toLng float64) ([]Route, error)
}

// Snapper finds the nearest highway point to a coordinate.
type Snapper interface {
	Nearest(ctx context.Context, lat, lng float64) (Stand, bool)
}

// CorridorSnapper chooses a legal, vehicle-accessible pickup point near the
// requested coordinate and close to the route the driver is expected to use.
type CorridorSnapper interface {
	NearestOnRoute(ctx context.Context, lat, lng float64, route []Point) (Stand, bool)
}

// NewRouter picks the provider: ROUTING_BASE_URL (self-hosted OSRM) wins over
// OpenRouteService. Returns nil when neither is configured.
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
}

// Result is the route plus the highway stand points at both ends.
type Result struct {
	ID        string `json:"id"`
	Provider  string `json:"provider,omitempty"`
	DistanceM int    `json:"distance_m"`
	DurationS int    `json:"duration_s"`
	// Via names the main roads, e.g. "A2 and Lokoja-Abuja Road"; empty when the provider gave none.
	Via           string  `json:"via,omitempty"`
	TrafficDelayS *int    `json:"traffic_delay_s,omitempty"`
	Geometry      []Point `json:"geometry"`
	From          Stand   `json:"from"`
	To            Stand   `json:"to"`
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

// Alternatives returns the provider's alternative driving routes, keeping
// the same highway-corridor snapping used by the single-route endpoint.
func (s *Service) Alternatives(ctx context.Context, fromLat, fromLng, toLat, toLng float64) ([]Result, error) {
	if s.router == nil {
		return nil, ErrNotConfigured
	}
	provider, ok := s.router.(AlternativeRouter)
	if !ok {
		one, err := s.Route(ctx, fromLat, fromLng, toLat, toLng)
		if err != nil {
			return nil, err
		}
		return []Result{one}, nil
	}
	routes, err := provider.Routes(ctx, fromLat, fromLng, toLat, toLng)
	if err != nil {
		return nil, err
	}
	out := make([]Result, 0, len(routes))
	for _, route := range routes {
		from, to := Stand{Lat: fromLat, Lng: fromLng}, Stand{Lat: toLat, Lng: toLng}
		if corridor, ok := s.snapper.(CorridorSnapper); ok && len(route.Geometry) >= 2 {
			from = s.snapOnRoute(ctx, corridor, fromLat, fromLng, route.Geometry)
			to = s.snapOnRoute(ctx, corridor, toLat, toLng, route.Geometry)
		} else if s.snapper != nil {
			from, to = s.snap(ctx, fromLat, fromLng), s.snap(ctx, toLat, toLng)
		}
		provider := s.providerOf(route)
		out = append(out, Result{
			ID: TaggedID(provider, route), Provider: provider, DistanceM: route.DistanceM, DurationS: route.DurationS, Via: route.Via, TrafficDelayS: route.TrafficDelayS, Geometry: route.Geometry,
			From: from, To: to,
		})
	}
	return out, nil
}

// Routes adapts the service's snapped alternative results to the router
// interface consumed by trip publishing.
func (s *Service) Routes(ctx context.Context, fromLat, fromLng, toLat, toLng float64) ([]Route, error) {
	results, err := s.Alternatives(ctx, fromLat, fromLng, toLat, toLng)
	if err != nil {
		return nil, err
	}
	out := make([]Route, 0, len(results))
	for _, result := range results {
		out = append(out, Route{
			ID: result.ID, Provider: result.Provider, DistanceM: result.DistanceM, DurationS: result.DurationS, Via: result.Via, TrafficDelayS: result.TrafficDelayS,
			Geometry: result.Geometry,
		})
	}
	return out, nil
}

// Route snaps both ends to the nearest highway (falling back to the raw
// coordinates when no highway is found) and gets the road route between them.
func (s *Service) Route(ctx context.Context, fromLat, fromLng, toLat, toLng float64) (Result, error) {
	if s.router == nil {
		return Result{}, ErrNotConfigured
	}

	if corridor, ok := s.snapper.(CorridorSnapper); ok {
		// Establish the likely corridor from the passenger's actual requested
		// points, then choose accessible meeting points close to that route.
		route, err := s.router.Route(ctx, fromLat, fromLng, toLat, toLng)
		if err != nil {
			return Result{}, err
		}
		from, to := Stand{Lat: fromLat, Lng: fromLng}, Stand{Lat: toLat, Lng: toLng}
		if len(route.Geometry) >= 2 {
			var wg sync.WaitGroup
			wg.Add(2)
			go func() {
				defer wg.Done()
				from = s.snapOnRoute(ctx, corridor, fromLat, fromLng, route.Geometry)
			}()
			go func() {
				defer wg.Done()
				to = s.snapOnRoute(ctx, corridor, toLat, toLng, route.Geometry)
			}()
			wg.Wait()
		}
		return s.result(route, from, to), nil
	}

	// Compatibility path for older snap providers: snap first, then route.
	from, to := s.snap(ctx, fromLat, fromLng), s.snap(ctx, toLat, toLng)
	route, err := s.router.Route(ctx, from.Lat, from.Lng, to.Lat, to.Lng)
	if err != nil {
		return Result{}, err
	}
	return s.result(route, from, to), nil
}

func (s *Service) snapOnRoute(ctx context.Context, snapper CorridorSnapper, lat, lng float64, route []Point) Stand {
	raw := Stand{Lat: lat, Lng: lng}
	if len(route) < 2 {
		return raw
	}
	var key strings.Builder
	fmt.Fprintf(&key, "%.4f,%.4f|", lat, lng)
	for _, p := range route {
		fmt.Fprintf(&key, "%.3f,%.3f;", p.Lat, p.Lng)
	}
	cacheKey := key.String()
	s.mu.Lock()
	if hit, ok := s.cache[cacheKey]; ok {
		s.mu.Unlock()
		return hit
	}
	s.mu.Unlock()
	hit, ok := snapper.NearestOnRoute(ctx, lat, lng, route)
	if !ok || (hit.Lat == 0 && hit.Lng == 0) {
		return raw
	}
	s.mu.Lock()
	s.cache[cacheKey] = hit
	s.mu.Unlock()
	return hit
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

// providerOf says who planned route: the router that made it, or the single
// engine behind the service.
func (s *Service) providerOf(route Route) string {
	if route.Provider != "" {
		return route.Provider
	}
	return ProviderName(s.router)
}

func (s *Service) result(route Route, from, to Stand) Result {
	provider := s.providerOf(route)
	return Result{
		ID: TaggedID(provider, route), Provider: provider,
		DistanceM: route.DistanceM, DurationS: route.DurationS, Via: route.Via, TrafficDelayS: route.TrafficDelayS, Geometry: route.Geometry, From: from, To: to,
	}
}

// GoogleAvailable is true when the router prefers Google and its breaker is
// closed or half-open. The app uses it to decide which map to show.
func (s *Service) GoogleAvailable() bool {
	g, ok := s.router.(interface{ GoogleAvailable() bool })
	return ok && g.GoogleAvailable()
}
