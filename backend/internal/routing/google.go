package routing

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
	"time"
)

var googleRoutesURL = "https://routes.googleapis.com/directions/v2:computeRoutes"

// GoogleRoutes implements Routes API (New) with traffic-aware driving estimates.
type GoogleRoutes struct {
	APIKey string
	Client *http.Client
}

func NewGoogleRoutes(apiKey string, client *http.Client) *GoogleRoutes {
	if client == nil {
		client = &http.Client{Timeout: 20 * time.Second}
	}
	return &GoogleRoutes{APIKey: strings.TrimSpace(apiKey), Client: client}
}

func (g *GoogleRoutes) Route(ctx context.Context, fromLat, fromLng, toLat, toLng float64) (Route, error) {
	body := map[string]any{
		"origin":      map[string]any{"location": map[string]any{"latLng": map[string]float64{"latitude": fromLat, "longitude": fromLng}}},
		"destination": map[string]any{"location": map[string]any{"latLng": map[string]float64{"latitude": toLat, "longitude": toLng}}},
		"travelMode":  "DRIVE", "routingPreference": "TRAFFIC_AWARE", "computeAlternativeRoutes": false,
		"polylineEncoding": "ENCODED_POLYLINE",
	}
	raw, err := json.Marshal(body)
	if err != nil {
		return Route{}, err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, googleRoutesURL, bytes.NewReader(raw))
	if err != nil {
		return Route{}, err
	}
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("X-Goog-Api-Key", g.APIKey)
	req.Header.Set("X-Goog-FieldMask", "routes.distanceMeters,routes.duration,routes.polyline.encodedPolyline")
	resp, err := g.Client.Do(req)
	if err != nil {
		return Route{}, err
	}
	defer resp.Body.Close()
	if resp.StatusCode != http.StatusOK {
		return Route{}, fmt.Errorf("Google Routes: status %d", resp.StatusCode)
	}
	var parsed struct {
		Routes []struct {
			Distance int    `json:"distanceMeters"`
			Duration string `json:"duration"`
			Polyline struct {
				Encoded string `json:"encodedPolyline"`
			} `json:"polyline"`
		} `json:"routes"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&parsed); err != nil {
		return Route{}, err
	}
	if len(parsed.Routes) == 0 {
		return Route{}, fmt.Errorf("Google Routes: no route returned")
	}
	r := parsed.Routes[0]
	var seconds float64
	if _, err := fmt.Sscanf(strings.TrimSuffix(r.Duration, "s"), "%f", &seconds); err != nil {
		return Route{}, fmt.Errorf("Google Routes: invalid duration %q", r.Duration)
	}
	pts, err := decodePolyline(r.Polyline.Encoded, 5)
	if err != nil {
		return Route{}, err
	}
	return Route{DistanceM: r.Distance, DurationS: int(seconds + 0.5), Geometry: downsample(pts, maxGeometryPoints)}, nil
}
