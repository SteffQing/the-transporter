package routing

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"strings"
)

// OSRM calls a self-hosted OSRM server's /route service.
type OSRM struct {
	BaseURL string
	Client  *http.Client
}

type osrmResponse struct {
	Code    string `json:"code"`
	Message string `json:"message"`
	Routes  []struct {
		Distance float64 `json:"distance"`
		Duration float64 `json:"duration"`
		Geometry struct {
			Coordinates [][]float64 `json:"coordinates"`
		} `json:"geometry"`
	} `json:"routes"`
}

func (o *OSRM) Route(ctx context.Context, fromLat, fromLng, toLat, toLng float64) (Route, error) {
	url := fmt.Sprintf("%s/route/v1/driving/%.6f,%.6f;%.6f,%.6f?overview=full&geometries=geojson&steps=false",
		strings.TrimRight(o.BaseURL, "/"), fromLng, fromLat, toLng, toLat)
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, url, nil)
	if err != nil {
		return Route{}, err
	}
	req.Header.Set("User-Agent", userAgent)
	req.Header.Set("Accept", "application/json")
	resp, err := o.Client.Do(req)
	if err != nil {
		return Route{}, fmt.Errorf("osrm: %w", err)
	}
	defer resp.Body.Close() //nolint:errcheck // read-only
	raw, _ := io.ReadAll(io.LimitReader(resp.Body, 8<<20))
	var parsed osrmResponse
	_ = json.Unmarshal(raw, &parsed)
	if resp.StatusCode != http.StatusOK || parsed.Code != "Ok" {
		msg := parsed.Message
		if msg == "" {
			msg = strings.TrimSpace(string(raw))
			if len(msg) > 200 {
				msg = msg[:200]
			}
		}
		return Route{}, fmt.Errorf("osrm: status %d: %s", resp.StatusCode, msg)
	}
	if len(parsed.Routes) == 0 {
		return Route{}, fmt.Errorf("osrm: no route returned")
	}
	r := parsed.Routes[0]
	pts := make([]Point, 0, len(r.Geometry.Coordinates))
	for _, c := range r.Geometry.Coordinates {
		if len(c) < 2 {
			continue
		}
		pts = append(pts, Point{Lat: c[1], Lng: c[0]})
	}
	return Route{
		DistanceM: int(r.Distance + 0.5),
		DurationS: int(r.Duration + 0.5),
		Geometry:  downsample(pts, maxGeometryPoints),
	}, nil
}
