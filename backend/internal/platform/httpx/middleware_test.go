package httpx

import (
	"net/http"
	"net/http/httptest"
	"testing"
)

// The logging middleware wraps the ResponseWriter. WebSocket handlers
// (coder/websocket) type-assert http.Hijacker on that wrapper, so it must keep
// implementing Hijack or /v1/ws answers 501 Not Implemented.
func TestLoggerPreservesHijacker(t *testing.T) {
	var hasHijacker bool
	srv := httptest.NewServer(Logger(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_, hasHijacker = w.(http.Hijacker)
		w.WriteHeader(http.StatusNoContent)
	})))
	defer srv.Close()

	res, err := http.Get(srv.URL)
	if err != nil {
		t.Fatal(err)
	}
	defer res.Body.Close()
	if !hasHijacker {
		t.Fatal("Logger's response wrapper hides http.Hijacker; WebSocket upgrades would fail with 501")
	}
}
