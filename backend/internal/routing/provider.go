package routing

import (
	"context"
	"errors"
	"strings"
)

// Provider names. They are in the "provider" field of a route and in front of
// its id ("ors:3f9a...").
const (
	ProviderGoogle = "google"
	ProviderORS    = "ors"
	ProviderOSRM   = "osrm"
)

func (*GoogleRoutes) ProviderName() string { return ProviderGoogle }
func (*ORS) ProviderName() string          { return ProviderORS }
func (*OSRM) ProviderName() string         { return ProviderOSRM }

// ProviderName is the name of the engine behind r, or "" when r does not say
// (a router that picks between engines tags each route itself).
func ProviderName(r any) string {
	if n, ok := r.(interface{ ProviderName() string }); ok {
		return n.ProviderName()
	}
	return ""
}

// TaggedID is the id the app sends back at publish: the provider that planned
// the route in front of the geometry fingerprint. With no provider it is just
// the fingerprint, as it was before routes were tagged.
func TaggedID(provider string, route Route) string {
	if provider == "" {
		return RouteID(route)
	}
	return provider + ":" + RouteID(route)
}

// SplitRouteID splits an id into provider and fingerprint. An old untagged id
// has no provider.
func SplitRouteID(id string) (provider, hash string) {
	if i := strings.IndexByte(id, ':'); i > 0 {
		return id[:i], id[i+1:]
	}
	return "", id
}

// ErrProviderUnavailable means the provider that planned a route can't plan
// it again right now (down, or no longer set up).
var ErrProviderUnavailable = errors.New("that routing provider is not available")

// ProviderRouter plans with one named provider, ignoring which one is
// preferred or whether its breaker is open. Publishing uses it to replan a
// route with the provider that made it.
type ProviderRouter interface {
	RoutesWith(ctx context.Context, provider string, fromLat, fromLng, toLat, toLng float64) ([]Route, error)
}
