package routing

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"net/http"
	"strings"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/breaker"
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

// Routes requests up to two alternative routes from Google Routes API.
func (g *GoogleRoutes) Routes(ctx context.Context, fromLat, fromLng, toLat, toLng float64) ([]Route, error) {
	if g.APIKey == "" {
		return nil, breaker.NoKey("Google Routes")
	}
	body := map[string]any{
		"origin":                   map[string]any{"location": map[string]any{"latLng": map[string]float64{"latitude": fromLat, "longitude": fromLng}}},
		"destination":              map[string]any{"location": map[string]any{"latLng": map[string]float64{"latitude": toLat, "longitude": toLng}}},
		"travelMode":               "DRIVE",
		"routingPreference":        "TRAFFIC_AWARE",
		"computeAlternativeRoutes": true,
		"polylineEncoding":         "ENCODED_POLYLINE",
	}
	raw, err := json.Marshal(body)
	if err != nil {
		return nil, err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, googleRoutesURL, bytes.NewReader(raw))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("X-Goog-Api-Key", g.APIKey)
	req.Header.Set("X-Goog-FieldMask", "routes.distanceMeters,routes.duration,routes.staticDuration,routes.description,routes.polyline.encodedPolyline")
	resp, err := g.Client.Do(req)
	if err != nil {
		return nil, breaker.StripURL(err)
	}
	defer resp.Body.Close()
	if err := breaker.FromHTTP("Google Routes", resp); err != nil {
		return nil, err
	}
	var parsed struct {
		Routes []struct {
			Distance       int    `json:"distanceMeters"`
			Duration       string `json:"duration"`
			Description    string `json:"description"`    // the main road, e.g. "A2"
			StaticDuration string `json:"staticDuration"` // the same drive with no traffic
			Polyline       struct {
				Encoded string `json:"encodedPolyline"`
			} `json:"polyline"`
		} `json:"routes"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&parsed); err != nil {
		return nil, err
	}
	if len(parsed.Routes) == 0 {
		return nil, fmt.Errorf("%w: Google Routes: no route returned", breaker.ErrNotDown)
	}
	out := make([]Route, 0, len(parsed.Routes))
	for _, r := range parsed.Routes {
		var seconds float64
		if _, err := fmt.Sscanf(strings.TrimSuffix(r.Duration, "s"), "%f", &seconds); err != nil {
			return nil, fmt.Errorf("Google Routes: invalid duration %q", r.Duration)
		}
		pts, err := decodePolyline(r.Polyline.Encoded, 5)
		if err != nil {
			return nil, err
		}
		out = append(out, Route{
			DistanceM:     r.Distance,
			DurationS:     int(seconds + 0.5),
			Via:           strings.TrimSpace(r.Description),
			TrafficDelayS: trafficDelay(seconds, r.StaticDuration),
			Geometry:      downsample(pts, maxGeometryPoints),
		})
	}
	if len(out) > 2 {
		out = out[:2]
	}
	return out, nil
}

func (g *GoogleRoutes) Route(ctx context.Context, fromLat, fromLng, toLat, toLng float64) (Route, error) {
	if g.APIKey == "" {
		return Route{}, breaker.NoKey("Google Routes")
	}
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
	req.Header.Set("X-Goog-FieldMask", "routes.distanceMeters,routes.duration,routes.staticDuration,routes.description,routes.polyline.encodedPolyline")
	resp, err := g.Client.Do(req)
	if err != nil {
		return Route{}, breaker.StripURL(err)
	}
	defer resp.Body.Close()
	if err := breaker.FromHTTP("Google Routes", resp); err != nil {
		return Route{}, err
	}
	var parsed struct {
		Routes []struct {
			Distance       int    `json:"distanceMeters"`
			Duration       string `json:"duration"`
			Description    string `json:"description"`    // the main road, e.g. "A2"
			StaticDuration string `json:"staticDuration"` // the same drive with no traffic
			Polyline       struct {
				Encoded string `json:"encodedPolyline"`
			} `json:"polyline"`
		} `json:"routes"`
	}
	if err := json.NewDecoder(resp.Body).Decode(&parsed); err != nil {
		return Route{}, err
	}
	if len(parsed.Routes) == 0 {
		return Route{}, fmt.Errorf("%w: Google Routes: no route returned", breaker.ErrNotDown)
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
	return Route{DistanceM: r.Distance, DurationS: int(seconds + 0.5), Via: strings.TrimSpace(r.Description), TrafficDelayS: trafficDelay(seconds, r.StaticDuration), Geometry: downsample(pts, maxGeometryPoints)}, nil
}

// trafficDelay is how much longer today's traffic makes the drive than empty
// roads would: Google's duration (traffic-aware) minus its staticDuration.
// Nil when Google didn't say, so "no delay" is never claimed without data.
func trafficDelay(withTraffic float64, static string) *int {
	var s float64
	if _, err := fmt.Sscanf(strings.TrimSuffix(static, "s"), "%f", &s); err != nil || static == "" {
		return nil
	}
	d := int(withTraffic - s + 0.5)
	if d < 0 {
		d = 0
	}
	return &d
}
