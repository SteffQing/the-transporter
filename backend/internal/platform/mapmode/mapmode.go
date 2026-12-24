// Package mapmode carries the app's X-Map header through a request. The app
// sends "X-Map: open" while it shows the open map, because Google's terms say
// Google places and routes may only appear on a Google map. Any other value,
// or none, means the normal Google-first behaviour.
package mapmode

import (
	"context"
	"net/http"
	"strings"
)

// Header is the request header the app sends.
const Header = "X-Map"

type key struct{}

// WithOpen marks ctx as a request that must get open-provider results only.
func WithOpen(ctx context.Context) context.Context { return context.WithValue(ctx, key{}, true) }

// Open reports whether ctx came from a request that asked for open results.
func Open(ctx context.Context) bool {
	v, _ := ctx.Value(key{}).(bool)
	return v
}

// FromRequest returns the request's context, marked open when the header says so.
func FromRequest(r *http.Request) context.Context {
	if strings.EqualFold(strings.TrimSpace(r.Header.Get(Header)), "open") {
		return WithOpen(r.Context())
	}
	return r.Context()
}
