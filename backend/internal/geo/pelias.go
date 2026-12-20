package geo

import (
	"context"
	"encoding/json"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"strconv"
	"strings"
	"time"
)

// PeliasBaseURL is the HeiGIT Pelias geocoder (the geocoding half of
// OpenRouteService; the old api.openrouteservice.org /geocode host was
// retired). It takes the same key as routing and has its own quota.
const PeliasBaseURL = "https://api.heigit.org/pelias/v1"

const peliasCountry = "NGA" // Nigeria, ISO alpha-3

// Pelias calls a HeiGIT Pelias geocoder. The public photon.komoot.io demo is
// heavily throttled and blocks app bursts, so Pelias (with the ORS key) is the
// default source; a self-hosted Photon can be selected instead.
type Pelias struct {
	BaseURL string
	APIKey  string
	Client  *http.Client
}

func NewPelias(baseURL, apiKey string) *Pelias {
	if strings.TrimSpace(baseURL) == "" {
		baseURL = PeliasBaseURL
	}
	return &Pelias{
		BaseURL: strings.TrimRight(baseURL, "/"),
		APIKey:  strings.TrimSpace(apiKey),
		Client:  &http.Client{Timeout: 4 * time.Second},
	}
}

type peliasFeature struct {
	Geometry struct {
		Coordinates []float64 `json:"coordinates"`
	} `json:"geometry"`
	Properties struct {
		Layer         string `json:"layer"` // locality, neighbourhood, venue, street, address, county, region, ...
		Source        string `json:"source"`
		Name          string `json:"name"`
		Locality      string `json:"locality"`
		Neighbourhood string `json:"neighbourhood"`
		Borough       string `json:"borough"`
		County        string `json:"county"`
		Region        string `json:"region"`
		Country       string `json:"country"`
		CountryA      string `json:"country_a"`
	} `json:"properties"`
}

type peliasResponse struct {
	Features []peliasFeature `json:"features"`
}

func (p *Pelias) do(ctx context.Context, path string, params url.Values) (peliasResponse, error) {
	var out peliasResponse
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, p.BaseURL+path+"?"+params.Encode(), nil)
	if err != nil {
		return out, err
	}
	req.Header.Set("Authorization", p.APIKey)
	req.Header.Set("User-Agent", userAgent)
	req.Header.Set("Accept", "application/json")
	resp, err := p.Client.Do(req)
	if err != nil {
		return out, err
	}
	defer resp.Body.Close() //nolint:errcheck // read-only
	if resp.StatusCode != http.StatusOK {
		return out, fmt.Errorf("geocoder: status %d", resp.StatusCode)
	}
	if err := json.NewDecoder(io.LimitReader(resp.Body, 2<<20)).Decode(&out); err != nil {
		return out, fmt.Errorf("geocoder: %w", err)
	}
	return out, nil
}

// Search uses Pelias autocomplete (type-ahead) restricted to Nigeria. lat/lng
// become focus.point so nearby places rank first.
func (p *Pelias) Search(ctx context.Context, q string, limit int, lat, lng *float64) ([]Place, error) {
	params := url.Values{
		"text": {q}, "size": {strconv.Itoa(limit)}, "lang": {"en"},
		"boundary.country": {peliasCountry},
	}
	if lat != nil && lng != nil {
		params.Set("focus.point.lat", strconv.FormatFloat(*lat, 'f', 5, 64))
		params.Set("focus.point.lon", strconv.FormatFloat(*lng, 'f', 5, 64))
	}
	res, err := p.do(ctx, "/autocomplete", params)
	if err != nil {
		return nil, err
	}
	out := make([]Place, 0, len(res.Features))
	for _, f := range res.Features {
		pr := f.Properties
		if pr.CountryA != "" && !strings.EqualFold(pr.CountryA, peliasCountry) && !strings.EqualFold(pr.Country, "Nigeria") {
			continue
		}
		if len(f.Geometry.Coordinates) < 2 {
			continue
		}
		name := strings.TrimSpace(pr.Name)
		if name == "" {
			continue
		}
		kind, ok := peliasKind(pr.Layer, name)
		if !ok {
			continue
		}
		area := ""
		if pr.Layer != "locality" { // a town is self-contained; its county/LGA would only clutter
			for _, a := range []string{pr.Locality, pr.Neighbourhood, pr.Borough, pr.County} {
				a = strings.TrimSpace(a)
				if a == "" || strings.EqualFold(a, name) || strings.EqualFold(a, strings.TrimSpace(pr.Region)) {
					continue
				}
				area = a
				break
			}
		}
		out = append(out, Place{
			Name: name, Area: area, State: strings.TrimSpace(pr.Region), Kind: kind,
			Lat: f.Geometry.Coordinates[1], Lng: f.Geometry.Coordinates[0],
		})
	}
	return out, nil
}

func peliasKind(layer, name string) (string, bool) {
	switch layer {
	case "locality":
		return "Town", true
	case "neighbourhood", "borough", "localadmin":
		return "Area", true
	case "street":
		lower := strings.ToLower(name)
		if strings.Contains(lower, "expressway") || strings.Contains(lower, "highway") {
			return "Highway", true
		}
		return "Road", true
	case "venue":
		return venueKind(name), true
	case "address":
		return "Address", true
	}
	return "", false
}

// venueKind labels a named place from Pelias's venue layer by its name, since
// Pelias doesn't expose the OSM category.
func venueKind(name string) string {
	n := strings.ToLower(name)
	has := func(words ...string) bool {
		for _, w := range words {
			if strings.Contains(n, w) {
				return true
			}
		}
		return false
	}
	switch {
	case has("motor park", "motorpark", "bus station", "bus stop", "bus terminal"):
		return "Bus station"
	case has("airport", "airfield"):
		return "Airport"
	case has("hospital", "clinic", "health cent", "healthcare", "maternity"):
		return "Hospital"
	case has("university", "college", "polytechnic", "school", "academy", "institute"):
		return "School"
	case has("mall"):
		return "Mall"
	case has("market"):
		return "Market"
	case has("stadium"):
		return "Stadium"
	case has("hotel"):
		return "Hotel"
	case has("church", "mosque", "masjid", "cathedral", "chapel"):
		return "Place of worship"
	case has("museum"):
		return "Museum"
	case has("filling station", "petrol", "fuel"):
		return "Fuel station"
	case has("police"):
		return "Police station"
	case has("bank"):
		return "Bank"
	case has("park"):
		return "Park"
	}
	return "Landmark"
}

// Reverse turns the rider's coordinates into the town they are in and its
// state. Pelias reverse returns nearby streets/venues whose "locality" is the
// town, so the town name is read from those before falling back to the LGA.
func (p *Pelias) Reverse(ctx context.Context, lat, lng float64) (Place, error) {
	res, err := p.reverse(ctx, lat, lng, 6)
	if err != nil {
		return Place{}, err
	}
	if len(res.Features) == 0 {
		return Place{}, nil
	}
	state := ""
	for _, f := range res.Features {
		if state == "" {
			state = strings.TrimSpace(f.Properties.Region)
		}
	}
	name, kind := "", ""
	for _, f := range res.Features {
		loc := strings.TrimSpace(f.Properties.Locality)
		if loc != "" && !strings.EqualFold(loc, state) {
			name, kind = loc, "Town"
			break
		}
	}
	if name == "" {
		for _, f := range res.Features {
			switch f.Properties.Layer {
			case "locality", "localadmin", "neighbourhood", "borough":
				if n := strings.TrimSpace(f.Properties.Name); n != "" {
					name, kind = n, "Area"
				}
			}
			if name != "" {
				break
			}
		}
	}
	if name == "" {
		for _, f := range res.Features {
			if c := strings.TrimSpace(f.Properties.County); c != "" && !strings.EqualFold(c, state) {
				name, kind = c, "Area"
				break
			}
		}
	}
	if name == "" {
		name = strings.TrimSpace(res.Features[0].Properties.Name)
	}
	return Place{Name: name, State: state, Kind: kind, Lat: lat, Lng: lng}, nil
}

// adminAt looks up the LGA (area) and state around a point for enriching OSM
// place results that carry no admin tags.
func (p *Pelias) adminAt(ctx context.Context, lat, lng float64) (area, state string, ok bool) {
	res, err := p.reverse(ctx, lat, lng, 4)
	if err != nil || len(res.Features) == 0 {
		return "", "", false
	}
	for _, f := range res.Features {
		if state == "" {
			state = strings.TrimSpace(f.Properties.Region)
		}
		if area == "" {
			if c := strings.TrimSpace(f.Properties.County); c != "" && !strings.EqualFold(c, state) {
				area = c
			}
		}
	}
	if state == "" {
		return "", "", false
	}
	return area, state, true
}

func (p *Pelias) reverse(ctx context.Context, lat, lng float64, size int) (peliasResponse, error) {
	return p.do(ctx, "/reverse", url.Values{
		"point.lat": {strconv.FormatFloat(lat, 'f', 5, 64)},
		"point.lon": {strconv.FormatFloat(lng, 'f', 5, 64)},
		"size":      {strconv.Itoa(size)},
		"lang":      {"en"},
	})
}
