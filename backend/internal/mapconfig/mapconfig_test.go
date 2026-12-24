package mapconfig

import (
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

type src bool

func (s src) GoogleAvailable() bool { return bool(s) }

func get(t *testing.T, sources ...Source) *httptest.ResponseRecorder {
	t.Helper()
	mux := http.NewServeMux()
	Routes(mux, sources...)
	rec := httptest.NewRecorder()
	// No Authorization header: the endpoint is public.
	mux.ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/v1/map-config", nil))
	return rec
}

func TestGoogleWhenBothAreAvailable(t *testing.T) {
	rec := get(t, src(true), src(true))
	if rec.Code != 200 || strings.TrimSpace(rec.Body.String()) != `{"map":"google"}` {
		t.Fatalf("%d %s", rec.Code, rec.Body)
	}
	if rec.Header().Get("Cache-Control") != "no-store" || rec.Header().Get("Content-Type") != "application/json" {
		t.Fatalf("headers = %v", rec.Header())
	}
}

func TestOpenWhenEitherIsDownOrMissing(t *testing.T) {
	for name, sources := range map[string][]Source{
		"places down": {src(false), src(true)},
		"routes down": {src(true), src(false)},
		"both down":   {src(false), src(false)},
		"nil source":  {src(true), nil},
		"no sources":  {},
	} {
		rec := get(t, sources...)
		if strings.TrimSpace(rec.Body.String()) != `{"map":"open"}` || rec.Header().Get("Cache-Control") != "no-store" {
			t.Fatalf("%s: %s %v", name, rec.Body, rec.Header())
		}
	}
}
