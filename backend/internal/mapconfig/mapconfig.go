// Package mapconfig answers GET /v1/map-config: which map the app should
// show. Google's terms say Google places and routes may only appear on a
// Google map, so the app shows the Google map only while the backend is
// answering from Google, and the open map otherwise.
package mapconfig

import "net/http"

// Source is a Google-first service (places or routes) that knows whether its
// Google side is usable right now.
type Source interface {
	// GoogleAvailable is true when Google is the first choice, is set up, and
	// its breaker is closed or half-open.
	GoogleAvailable() bool
}

// Choose returns "google" when every source has Google available, else "open".
// No sources, or a nil source, means open.
func Choose(sources ...Source) string {
	if len(sources) == 0 {
		return "open"
	}
	for _, s := range sources {
		if s == nil || !s.GoogleAvailable() {
			return "open"
		}
	}
	return "google"
}

// Handler serves the answer as {"map":"google"} or {"map":"open"}. It is
// public (no sign-in) and never cached, because the answer changes when
// Google goes down or comes back.
func Handler(sources ...Source) http.HandlerFunc {
	return func(w http.ResponseWriter, r *http.Request) {
		w.Header().Set("Cache-Control", "no-store")
		w.Header().Set("Content-Type", "application/json")
		_, _ = w.Write([]byte(`{"map":"` + Choose(sources...) + `"}` + "\n"))
	}
}

// Routes registers GET /v1/map-config.
func Routes(mux *http.ServeMux, sources ...Source) {
	mux.HandleFunc("GET /v1/map-config", Handler(sources...))
}
