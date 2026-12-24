package routing

import (
	"context"
	"fmt"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/breaker"
	"github.com/steffqing/the-transporter/backend/internal/platform/mapmode"
)

// primaryTimeout caps one call to the first-choice provider so a slow Google
// leaves time for the fallback. A variable so tests can shorten it.
var primaryTimeout = 8 * time.Second

// Fallback plans with the first-choice provider (Google) behind a breaker and
// uses the backup (ORS or OSRM) while the first choice is down, when it fails
// in the middle of a request, or when the request asks for open results
// (X-Map: open). Every route says which provider planned it.
type Fallback struct {
	primary, backup Router
	primaryName     string
	backupName      string
	br              *breaker.Breaker
}

// NewFallback returns the router. backup may be nil: then nothing is tried
// after the first choice fails.
func NewFallback(primary, backup Router, br *breaker.Breaker) *Fallback {
	return &Fallback{
		primary: primary, backup: backup, br: br,
		primaryName: ProviderName(primary), backupName: ProviderName(backup),
	}
}

// GoogleAvailable is true when the first choice is set up and its breaker is
// closed or half-open.
func (f *Fallback) GoogleAvailable() bool { return f.primary != nil && f.br.Available() }

// alternatives asks r for its routes, or its one route when it has no
// alternatives.
func alternatives(ctx context.Context, r Router, fromLat, fromLng, toLat, toLng float64) ([]Route, error) {
	if alt, ok := r.(AlternativeRouter); ok {
		return alt.Routes(ctx, fromLat, fromLng, toLat, toLng)
	}
	one, err := r.Route(ctx, fromLat, fromLng, toLat, toLng)
	if err != nil {
		return nil, err
	}
	return []Route{one}, nil
}

func tag(routes []Route, provider string) []Route {
	for i := range routes {
		routes[i].Provider = provider
	}
	return routes
}

// Routes returns the alternatives from the first choice, else from the backup.
func (f *Fallback) Routes(ctx context.Context, fromLat, fromLng, toLat, toLng float64) ([]Route, error) {
	if mapmode.Open(ctx) || !f.br.Available() {
		return f.fromBackup(ctx, fromLat, fromLng, toLat, toLng)
	}
	var routes []Route
	err := f.br.Call(func() error {
		cctx, cancel := context.WithTimeout(ctx, primaryTimeout)
		defer cancel()
		var err error
		routes, err = alternatives(cctx, f.primary, fromLat, fromLng, toLat, toLng)
		return err
	})
	if err == nil {
		return tag(routes, f.primaryName), nil
	}
	if f.backup == nil || breaker.Canceled(err) {
		return nil, err
	}
	return f.fromBackup(ctx, fromLat, fromLng, toLat, toLng)
}

func (f *Fallback) fromBackup(ctx context.Context, fromLat, fromLng, toLat, toLng float64) ([]Route, error) {
	if f.backup == nil {
		return nil, ErrNotConfigured
	}
	routes, err := alternatives(ctx, f.backup, fromLat, fromLng, toLat, toLng)
	if err != nil {
		return nil, err
	}
	return tag(routes, f.backupName), nil
}

// Route returns one route, with the same rules as Routes.
func (f *Fallback) Route(ctx context.Context, fromLat, fromLng, toLat, toLng float64) (Route, error) {
	routes, err := f.Routes(ctx, fromLat, fromLng, toLat, toLng)
	if err != nil {
		return Route{}, err
	}
	if len(routes) == 0 {
		return Route{}, fmt.Errorf("no route returned")
	}
	return routes[0], nil
}

// RoutesWith plans with the named provider only, whatever the breaker says.
// It returns ErrProviderUnavailable when that provider is not set up or its
// call fails: swapping in the other provider would move the driver onto a
// different corridor, so the caller must ask the driver to pick again.
func (f *Fallback) RoutesWith(ctx context.Context, provider string, fromLat, fromLng, toLat, toLng float64) ([]Route, error) {
	var r Router
	switch {
	case provider != "" && provider == f.primaryName && f.primary != nil:
		r = f.primary
	case provider != "" && provider == f.backupName && f.backup != nil:
		r = f.backup
	default:
		return nil, fmt.Errorf("%w: %s", ErrProviderUnavailable, provider)
	}
	cctx, cancel := context.WithTimeout(ctx, primaryTimeout)
	defer cancel()
	routes, err := alternatives(cctx, r, fromLat, fromLng, toLat, toLng)
	if err != nil {
		return nil, fmt.Errorf("%w: %s: %w", ErrProviderUnavailable, provider, err)
	}
	return tag(routes, provider), nil
}
