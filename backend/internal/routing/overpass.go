package routing

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"log/slog"
	"math"
	"net/http"
	"net/url"
	"strings"
	"time"
)

// DefaultOverpassURL is a public OpenStreetMap France Overpass instance; the
// main overpass-api.de server is frequently at capacity. Point OVERPASS_URL at
// a self-hosted instance later.
const DefaultOverpassURL = "https://overpass.openstreetmap.fr/api/interpreter"

const snapRadiusM = 15000

// Overpass snaps a coordinate to the nearest highway (motorway, trunk or
// primary road) using the OpenStreetMap Overpass API.
type Overpass struct {
	URL    string
	Client *http.Client
}

func NewOverpass(baseURL string) *Overpass {
	if strings.TrimSpace(baseURL) == "" {
		baseURL = DefaultOverpassURL
	}
	return &Overpass{URL: strings.TrimSpace(baseURL), Client: &http.Client{Timeout: 12 * time.Second}}
}

type overpassResponse struct {
	Elements []struct {
		Type     string `json:"type"`
		Geometry []struct {
			Lat float64 `json:"lat"`
			Lon float64 `json:"lon"`
		} `json:"geometry"`
		Tags map[string]string `json:"tags"`
	} `json:"elements"`
}

// Nearest finds the closest point on a highway near lat/lng. ok=false when no
// highway is close or the Overpass server fails (the caller keeps the raw point).
func (o *Overpass) Nearest(ctx context.Context, lat, lng float64) (Stand, bool) {
	query := fmt.Sprintf(`[out:json][timeout:10];way(around:%d,%.5f,%.5f)["highway"~"^(motorway|trunk|primary)$"];out geom;`, snapRadiusM, lat, lng)
	form := url.Values{"data": {query}}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, o.URL, strings.NewReader(form.Encode()))
	if err != nil {
		return Stand{}, false
	}
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	req.Header.Set("User-Agent", userAgent)
	resp, err := o.Client.Do(req)
	if err != nil {
		slog.Warn("overpass snap failed", "err", err)
		return Stand{}, false
	}
	defer resp.Body.Close() //nolint:errcheck // read-only
	if resp.StatusCode != http.StatusOK {
		slog.Warn("overpass snap failed", "status", resp.StatusCode)
		return Stand{}, false
	}
	var parsed overpassResponse
	if err := json.NewDecoder(io.LimitReader(resp.Body, 8<<20)).Decode(&parsed); err != nil {
		slog.Warn("overpass snap decode failed", "err", err)
		return Stand{}, false
	}
	best := Stand{}
	bestD := math.MaxFloat64
	for _, el := range parsed.Elements {
		if el.Type != "way" || len(el.Geometry) < 2 {
			continue
		}
		for i := 0; i+1 < len(el.Geometry); i++ {
			a, b := el.Geometry[i], el.Geometry[i+1]
			pLat, pLng, d := closestOnSegment(lat, lng, a.Lat, a.Lon, b.Lat, b.Lon)
			if d < bestD {
				bestD = d
				best = Stand{Lat: pLat, Lng: pLng, DistanceM: int(d + 0.5), Highway: el.Tags["name"], Ref: el.Tags["ref"]}
				if best.Highway == "" {
					best.Highway = roadClass(el.Tags["highway"])
				}
			}
		}
	}
	if bestD == math.MaxFloat64 {
		return Stand{}, false
	}
	return best, true
}

// NearestOnRoute searches for a vehicle-accessible major road near the
// requested point, then rejects candidates that are not close to the route
// corridor. Motorways are deliberately excluded: a motorway carriageway is
// not a safe passenger meeting point.
func (o *Overpass) NearestOnRoute(ctx context.Context, lat, lng float64, route []Point) (Stand, bool) {
	if len(route) < 2 {
		return Stand{}, false
	}
	query := fmt.Sprintf(`[out:json][timeout:10];way(around:%d,%.5f,%.5f)["highway"~"^(trunk|primary|secondary|trunk_link|primary_link|secondary_link)$"]["access"!~"^(no|private)$"]["motor_vehicle"!~"^(no|private)$"]["motorcar"!~"^(no|private)$"];out geom;`, snapRadiusM, lat, lng)
	form := url.Values{"data": {query}}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, o.URL, strings.NewReader(form.Encode()))
	if err != nil {
		return Stand{}, false
	}
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	req.Header.Set("User-Agent", userAgent)
	resp, err := o.Client.Do(req)
	if err != nil {
		slog.Warn("overpass corridor snap failed", "err", err)
		return Stand{}, false
	}
	defer resp.Body.Close() //nolint:errcheck // read-only
	if resp.StatusCode != http.StatusOK {
		slog.Warn("overpass corridor snap failed", "status", resp.StatusCode)
		return Stand{}, false
	}
	var parsed overpassResponse
	if err := json.NewDecoder(io.LimitReader(resp.Body, 8<<20)).Decode(&parsed); err != nil {
		slog.Warn("overpass corridor snap decode failed", "err", err)
		return Stand{}, false
	}

	const maxCorridorDistanceM = 2500.0
	best := Stand{}
	bestScore := math.MaxFloat64
	for _, el := range parsed.Elements {
		if el.Type != "way" || len(el.Geometry) < 2 || restrictedRoad(el.Tags) {
			continue
		}
		for i := 0; i+1 < len(el.Geometry); i++ {
			a, b := el.Geometry[i], el.Geometry[i+1]
			pLat, pLng, fromDistance := closestOnSegment(lat, lng, a.Lat, a.Lon, b.Lat, b.Lon)
			routeDistance := math.MaxFloat64
			for j := 0; j+1 < len(route); j++ {
				_, _, d := closestOnSegment(pLat, pLng, route[j].Lat, route[j].Lng, route[j+1].Lat, route[j+1].Lng)
				if d < routeDistance {
					routeDistance = d
				}
			}
			if routeDistance > maxCorridorDistanceM {
				continue
			}
			// Prefer a road that is both reachable from the requested place and
			// genuinely follows the selected route, not merely the nearest highway.
			score := fromDistance + routeDistance*1.5
			if score < bestScore {
				bestScore = score
				best = Stand{
					Lat: pLat, Lng: pLng, DistanceM: int(fromDistance + 0.5),
					Highway: el.Tags["name"], Ref: el.Tags["ref"],
				}
				if best.Highway == "" {
					best.Highway = roadClass(el.Tags["highway"])
				}
			}
		}
	}
	if bestScore == math.MaxFloat64 {
		return Stand{}, false
	}
	return best, true
}

func restrictedRoad(tags map[string]string) bool {
	for _, key := range []string{"access", "motor_vehicle", "motorcar"} {
		if value := strings.ToLower(tags[key]); value == "no" || value == "private" {
			return true
		}
	}
	return false
}

// closestOnSegment projects (lat, lng) onto the segment a-b (equirectangular
// approximation, plenty accurate over a few kilometres).
func closestOnSegment(lat, lng, aLat, aLng, bLat, bLng float64) (float64, float64, float64) {
	cosLat := math.Cos(lat * math.Pi / 180)
	if cosLat < 0.01 {
		cosLat = 0.01
	}
	ax, ay := (aLng-lng)*cosLat, aLat-lat
	bx, by := (bLng-lng)*cosLat, bLat-lat
	dx, dy := bx-ax, by-ay
	den := dx*dx + dy*dy
	t := 0.0
	if den > 0 {
		t = -(ax*dx + ay*dy) / den
		if t < 0 {
			t = 0
		} else if t > 1 {
			t = 1
		}
	}
	pLat := aLat + t*(bLat-aLat)
	pLng := aLng + t*(bLng-aLng)
	return pLat, pLng, haversineM(lat, lng, pLat, pLng)
}

func roadClass(highway string) string {
	switch highway {
	case "motorway":
		return "Motorway"
	case "trunk":
		return "Trunk road"
	case "primary", "primary_link":
		return "Primary road"
	case "secondary", "secondary_link":
		return "Secondary road"
	case "trunk_link":
		return "Trunk road"
	default:
		return "Highway"
	}
}
