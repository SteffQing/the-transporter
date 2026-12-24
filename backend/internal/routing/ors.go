package routing

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"math"
	"net/http"
	"strings"
)

const maxGeometryPoints = 300

// ORS calls the OpenRouteService directions API (driving-car).
type ORS struct {
	BaseURL string
	APIKey  string
	Client  *http.Client
}

type orsResponse struct {
	Routes []struct {
		Summary struct {
			Distance float64 `json:"distance"`
			Duration float64 `json:"duration"`
		} `json:"summary"`
		Geometry string `json:"geometry"` // encoded polyline, precision 5
	} `json:"routes"`
	Error *struct {
		Message string `json:"message"`
	} `json:"error"`
}

// ORS's public servers only plan alternatives when the approximated route is
// at most 100 km; longer trips get one route. The straight line is shorter
// than the road, so a margin keeps us under their estimate.
const orsAlternativesMaxM = 85_000

// Routes asks ORS for up to two distinct driving alternatives, or for the one
// route when the trip is too long for ORS's alternatives.
func (o *ORS) Routes(ctx context.Context, fromLat, fromLng, toLat, toLng float64) ([]Route, error) {
	if haversineM(fromLat, fromLng, toLat, toLng) > orsAlternativesMaxM {
		return o.oneRoute(ctx, fromLat, fromLng, toLat, toLng)
	}
	routes, err := o.alternatives(ctx, fromLat, fromLng, toLat, toLng)
	if err != nil && strings.Contains(err.Error(), "alternative Routes") {
		// Their estimate of the road was over the limit after all.
		return o.oneRoute(ctx, fromLat, fromLng, toLat, toLng)
	}
	return routes, err
}

func (o *ORS) oneRoute(ctx context.Context, fromLat, fromLng, toLat, toLng float64) ([]Route, error) {
	r, err := o.Route(ctx, fromLat, fromLng, toLat, toLng)
	if err != nil {
		return nil, err
	}
	return []Route{r}, nil
}

func (o *ORS) alternatives(ctx context.Context, fromLat, fromLng, toLat, toLng float64) ([]Route, error) {
	base := o.BaseURL
	if base == "" {
		base = ORSBaseURL
	}
	body, err := json.Marshal(map[string]any{
		"coordinates":        [][]float64{{fromLng, fromLat}, {toLng, toLat}},
		"instructions":       false,
		"alternative_routes": map[string]any{"target_count": 2, "share_factor": 0.6, "weight_factor": 1.4},
	})
	if err != nil {
		return nil, err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost,
		strings.TrimRight(base, "/")+"/v2/directions/driving-car", bytes.NewReader(body))
	if err != nil {
		return nil, err
	}
	req.Header.Set("Authorization", o.APIKey)
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("Accept", "application/json")
	req.Header.Set("User-Agent", userAgent)
	resp, err := o.Client.Do(req)
	if err != nil {
		return nil, fmt.Errorf("ors: %w", err)
	}
	defer resp.Body.Close() //nolint:errcheck // read-only
	raw, _ := io.ReadAll(io.LimitReader(resp.Body, 4<<20))
	var parsed orsResponse
	_ = json.Unmarshal(raw, &parsed)
	if resp.StatusCode != http.StatusOK {
		msg := strings.TrimSpace(string(raw))
		if parsed.Error != nil && parsed.Error.Message != "" {
			msg = parsed.Error.Message
		}
		if len(msg) > 200 {
			msg = msg[:200]
		}
		return nil, fmt.Errorf("ors: status %d: %s", resp.StatusCode, msg)
	}
	if len(parsed.Routes) == 0 {
		return nil, fmt.Errorf("ors: no route returned")
	}
	out := make([]Route, 0, len(parsed.Routes))
	for _, r := range parsed.Routes {
		pts, err := decodePolyline(r.Geometry, 5)
		if err != nil {
			return nil, fmt.Errorf("ors: %w", err)
		}
		out = append(out, Route{
			DistanceM: int(r.Summary.Distance + 0.5),
			DurationS: int(r.Summary.Duration + 0.5),
			Geometry:  downsample(pts, maxGeometryPoints),
		})
	}
	return out, nil
}

func (o *ORS) Route(ctx context.Context, fromLat, fromLng, toLat, toLng float64) (Route, error) {
	base := o.BaseURL
	if base == "" {
		base = ORSBaseURL
	}
	body, err := json.Marshal(map[string]any{
		"coordinates":  [][]float64{{fromLng, fromLat}, {toLng, toLat}},
		"instructions": false,
	})
	if err != nil {
		return Route{}, err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost,
		strings.TrimRight(base, "/")+"/v2/directions/driving-car", bytes.NewReader(body))
	if err != nil {
		return Route{}, err
	}
	req.Header.Set("Authorization", o.APIKey)
	req.Header.Set("Content-Type", "application/json")
	req.Header.Set("Accept", "application/json")
	req.Header.Set("User-Agent", userAgent)
	resp, err := o.Client.Do(req)
	if err != nil {
		return Route{}, fmt.Errorf("ors: %w", err)
	}
	defer resp.Body.Close() //nolint:errcheck // read-only
	raw, _ := io.ReadAll(io.LimitReader(resp.Body, 4<<20))
	var parsed orsResponse
	_ = json.Unmarshal(raw, &parsed)
	if resp.StatusCode != http.StatusOK {
		msg := strings.TrimSpace(string(raw))
		if parsed.Error != nil && parsed.Error.Message != "" {
			msg = parsed.Error.Message
		}
		if len(msg) > 200 {
			msg = msg[:200]
		}
		return Route{}, fmt.Errorf("ors: status %d: %s", resp.StatusCode, msg)
	}
	if len(parsed.Routes) == 0 {
		return Route{}, fmt.Errorf("ors: no route returned")
	}
	r := parsed.Routes[0]
	pts, err := decodePolyline(r.Geometry, 5)
	if err != nil {
		return Route{}, fmt.Errorf("ors: %w", err)
	}
	return Route{
		DistanceM: int(r.Summary.Distance + 0.5),
		DurationS: int(r.Summary.Duration + 0.5),
		Geometry:  downsample(pts, maxGeometryPoints),
	}, nil
}

// decodePolyline decodes a Google-style encoded polyline (precision 5 for ORS).
func decodePolyline(s string, precision int) ([]Point, error) {
	factor := math.Pow(10, float64(precision))
	pts := make([]Point, 0, len(s)/4)
	var lat, lng int64
	i := 0
	next := func() (int64, bool) {
		var result int64
		var shift uint
		for {
			if i >= len(s) {
				return 0, false
			}
			b := int64(s[i]) - 63
			i++
			result |= (b & 0x1f) << shift
			shift += 5
			if b < 0x20 {
				break
			}
		}
		if result&1 != 0 {
			return ^(result >> 1), true
		}
		return result >> 1, true
	}
	for i < len(s) {
		dLat, ok := next()
		if !ok {
			return nil, fmt.Errorf("bad polyline")
		}
		dLng, ok := next()
		if !ok {
			return nil, fmt.Errorf("bad polyline")
		}
		lat += dLat
		lng += dLng
		pts = append(pts, Point{Lat: float64(lat) / factor, Lng: float64(lng) / factor})
	}
	return pts, nil
}

// downsample keeps at most max points, preserving order and the last point.
func downsample(pts []Point, max int) []Point {
	if max <= 1 || len(pts) <= max {
		return pts
	}
	step := float64(len(pts)-1) / float64(max-1)
	out := make([]Point, 0, max)
	for i := 0; i < max-1; i++ {
		out = append(out, pts[int(float64(i)*step+0.5)])
	}
	out = append(out, pts[len(pts)-1])
	return out
}
