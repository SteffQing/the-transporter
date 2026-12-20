package geo

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"math"
	"net/http"
	"net/url"
	"regexp"
	"sort"
	"strings"
	"time"
)

// DefaultOverpassURL is the public OpenStreetMap France Overpass mirror; the
// main overpass-api.de server is frequently at capacity.
const DefaultOverpassURL = "https://overpass.openstreetmap.fr/api/interpreter"

// nigeriaBBoxOSM is (south,west,north,east) for Overpass.
const nigeriaBBoxOSM = "4.2,2.6,14.0,14.7"

// Overpass adds OpenStreetMap towns/villages/areas and junctions to place
// search. Pelias's index misses small OSM-only towns (e.g. Zariagi, Kogi) and
// junction nodes (e.g. Ganaja Junction), which the OSM data itself has.
type Overpass struct {
	URL    string
	Client *http.Client
}

func NewOverpass(baseURL string) *Overpass {
	if strings.TrimSpace(baseURL) == "" {
		baseURL = DefaultOverpassURL
	}
	return &Overpass{URL: strings.TrimSpace(baseURL), Client: &http.Client{Timeout: 5 * time.Second}}
}

type overpassResponse struct {
	Elements []struct {
		Type string            `json:"type"`
		Lat  float64           `json:"lat"`
		Lon  float64           `json:"lon"`
		Tags map[string]string `json:"tags"`
	} `json:"elements"`
}

func (o *Overpass) query(ctx context.Context, ql string) (overpassResponse, error) {
	var out overpassResponse
	form := url.Values{"data": {ql}}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, o.URL, strings.NewReader(form.Encode()))
	if err != nil {
		return out, err
	}
	req.Header.Set("Content-Type", "application/x-www-form-urlencoded")
	req.Header.Set("User-Agent", userAgent)
	resp, err := o.Client.Do(req)
	if err != nil {
		return out, err
	}
	defer resp.Body.Close() //nolint:errcheck // read-only
	if resp.StatusCode != http.StatusOK {
		return out, fmt.Errorf("overpass: status %d", resp.StatusCode)
	}
	if err := json.NewDecoder(io.LimitReader(resp.Body, 8<<20)).Decode(&out); err != nil {
		return out, fmt.Errorf("overpass: %w", err)
	}
	return out, nil
}

var osmSettlementKinds = map[string]string{
	"city": "City", "town": "Town", "village": "Village", "hamlet": "Village",
	"suburb": "Area", "neighbourhood": "Area", "quarter": "Area", "locality": "Area", "borough": "Area",
}

// Places finds OSM towns, villages, areas and junctions whose name starts
// with q. Results are ranked nearest to the rider first when their location
// is known (otherwise exact matches, then shorter names). Failures return no
// places; place search still works from Pelias.
func (o *Overpass) Places(ctx context.Context, q string, lat, lng *float64, limit int) []Place {
	wanted := strings.ToLower(strings.TrimSpace(q))
	pattern := overpassNameRegex(q)
	if pattern == "" || limit <= 0 {
		return nil
	}
	ql := fmt.Sprintf(
		`[out:json][timeout:6];(node["place"~"^(city|town|village|hamlet|suburb|neighbourhood|quarter|locality|borough)$"]["name"~"^%s",i](%s);node["junction"]["name"~"^%s",i](%s););out body 25;`,
		pattern, nigeriaBBoxOSM, pattern, nigeriaBBoxOSM,
	)
	res, err := o.query(ctx, ql)
	if err != nil {
		return nil
	}
	out := make([]Place, 0, len(res.Elements))
	for _, e := range res.Elements {
		if e.Type != "node" {
			continue
		}
		name := strings.TrimSpace(e.Tags["name"])
		if name == "" {
			continue
		}
		kind := ""
		if e.Tags["place"] != "" {
			if k, ok := osmSettlementKinds[e.Tags["place"]]; ok {
				kind = k
			}
		} else if e.Tags["junction"] != "" {
			kind = "Junction"
		}
		if kind == "" {
			continue
		}
		out = append(out, Place{Name: name, Kind: kind, Lat: e.Lat, Lng: e.Lon})
	}
	if lat != nil && lng != nil {
		sort.SliceStable(out, func(i, j int) bool {
			return haversineM(*lat, *lng, out[i].Lat, out[i].Lng) < haversineM(*lat, *lng, out[j].Lat, out[j].Lng)
		})
	} else {
		sort.SliceStable(out, func(i, j int) bool {
			a, b := strings.ToLower(out[i].Name), strings.ToLower(out[j].Name)
			ae, be := a == wanted, b == wanted
			if ae != be {
				return ae
			}
			if len([]rune(a)) != len([]rune(b)) {
				return len([]rune(a)) < len([]rune(b))
			}
			return a < b
		})
	}
	if len(out) > limit {
		out = out[:limit]
	}
	return out
}

// overpassNameRegex turns the typed query into a safe case-insensitive prefix
// pattern: regex metacharacters and Overpass string/comment characters are
// stripped or escaped.
func overpassNameRegex(q string) string {
	q = strings.TrimSpace(q)
	q = strings.NewReplacer(`"`, "", "#", "", "\\", "").Replace(q)
	if r := []rune(q); len(r) > 40 {
		q = string(r[:40])
	}
	q = strings.TrimSpace(q)
	if q == "" {
		return ""
	}
	return regexp.QuoteMeta(q)
}

// adminAt returns the LGA (area) and state around a point, used to enrich
// OSM place results that have no admin tags.
func (o *Overpass) adminAt(ctx context.Context, lat, lng float64) (area, state string, ok bool) {
	ql := fmt.Sprintf(`[out:json][timeout:6];is_in(%.6f,%.6f);out tags;`, lat, lng)
	res, err := o.query(ctx, ql)
	if err != nil {
		return "", "", false
	}
	for _, e := range res.Elements {
		if e.Type != "area" || e.Tags["boundary"] != "administrative" {
			continue
		}
		switch e.Tags["admin_level"] {
		case "4":
			if state == "" {
				state = strings.TrimSpace(e.Tags["name"])
			}
		case "6":
			if area == "" {
				area = strings.TrimSpace(e.Tags["name"])
			}
		}
	}
	if state == "" {
		return "", "", false
	}
	return area, state, true
}

func haversineM(lat1, lng1, lat2, lng2 float64) float64 {
	const earthR = 6_371_000.0
	rad := math.Pi / 180
	dLat := (lat2 - lat1) * rad
	dLng := (lng2 - lng1) * rad
	h := math.Sin(dLat/2)*math.Sin(dLat/2) +
		math.Cos(lat1*rad)*math.Cos(lat2*rad)*math.Sin(dLng/2)*math.Sin(dLng/2)
	return 2 * earthR * math.Asin(math.Sqrt(h))
}
