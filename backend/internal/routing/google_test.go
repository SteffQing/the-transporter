package routing

import (
	"context"
	"fmt"
	"io"
	"net/http"
	"net/http/httptest"
	"strings"
	"testing"
)

func TestGoogleRoutesRequestsTrafficAwareRoute(t *testing.T) {
	poly := encodePolyline([]Point{{7.80, 6.74}, {9.61, 6.55}}, 5)
	var key, mask, body string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		key, mask = r.Header.Get("X-Goog-Api-Key"), r.Header.Get("X-Goog-FieldMask")
		raw, _ := io.ReadAll(r.Body)
		body = string(raw)
		w.Header().Set("Content-Type", "application/json")
		_, _ = fmt.Fprintf(w, `{"routes":[{"distanceMeters":322457,"duration":"12893s","polyline":{"encodedPolyline":%q}}]}`, poly)
	}))
	defer srv.Close()
	old := googleRoutesURL
	googleRoutesURL = srv.URL
	defer func() { googleRoutesURL = old }()
	g := NewGoogleRoutes("routes-key", srv.Client())
	got, err := g.Route(context.Background(), 7.80, 6.74, 9.61, 6.55)
	if err != nil {
		t.Fatal(err)
	}
	if key != "routes-key" || !strings.Contains(mask, "routes.duration") || !strings.Contains(body, "TRAFFIC_AWARE") {
		t.Fatalf("request key=%q mask=%q body=%q", key, mask, body)
	}
	if got.DistanceM != 322457 || got.DurationS != 12893 || len(got.Geometry) != 2 {
		t.Fatalf("route = %+v", got)
	}
}
