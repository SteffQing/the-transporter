// Package geo finds towns, cities and areas for the rider's location search.
// Places come from Photon (OpenStreetMap data, Nigeria only). When the rider's
// coordinates are known, places in their state are ranked first.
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
	"sync"
	"time"
)

// Place is a town, city or area the rider can search for.
type Place struct {
	Name  string  `json:"name"`            // "Lokoja"
	Area  string  `json:"area,omitempty"`  // nearby town/city/LGA when it adds context: "Ganaja"
	State string  `json:"state,omitempty"` // "Kogi"
	Lat   float64 `json:"lat"`
	Lng   float64 `json:"lng"`
}

// Geocoder is the place lookup. Photon talks to photon.komoot.io; a
// self-hosted Photon/Pelias can be dropped in behind the same interface.
type Geocoder interface {
	// Search returns places matching q. lat/lng, when set, bias results nearby.
	Search(ctx context.Context, q string, limit int, lat, lng *float64) ([]Place, error)
	// Reverse returns the place (at least its state) at lat/lng.
	Reverse(ctx context.Context, lat, lng float64) (Place, error)
}

const userAgent = "Transporter/0.1 (+https://transporter.robin-syndicate.xyz)"

// Photon calls a Photon geocoder over HTTP.
type Photon struct {
	BaseURL string
	Client  *http.Client
}

func NewPhoton(baseURL string) *Photon {
	return &Photon{BaseURL: strings.TrimRight(baseURL, "/"), Client: &http.Client{Timeout: 8 * time.Second}}
}

type photonResponse struct {
	Features []struct {
		Geometry struct {
			Coordinates []float64 `json:"coordinates"`
		} `json:"geometry"`
		Properties struct {
			Name        string `json:"name"`
			City        string `json:"city"`
			District    string `json:"district"`
			County      string `json:"county"`
			State       string `json:"state"`
			Country     string `json:"country"`
			CountryCode string `json:"countrycode"`
			OSMKey      string `json:"osm_key"`
			OSMValue    string `json:"osm_value"`
		} `json:"properties"`
	} `json:"features"`
}

func (p *Photon) do(ctx context.Context, path string, params url.Values) (photonResponse, error) {
	var out photonResponse
	req, err := http.NewRequestWithContext(ctx, http.MethodGet, p.BaseURL+path+"?"+params.Encode(), nil)
	if err != nil {
		return out, err
	}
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

var settlementTypes = map[string]bool{
	"city": true, "town": true, "village": true, "hamlet": true, "suburb": true,
	"neighbourhood": true, "quarter": true, "locality": true, "borough": true,
}

func isNigeria(country, code string) bool {
	return strings.EqualFold(strings.TrimSpace(code), "NG") ||
		strings.EqualFold(strings.TrimSpace(country), "Nigeria")
}

func (p *Photon) Search(ctx context.Context, q string, limit int, lat, lng *float64) ([]Place, error) {
	params := url.Values{"q": {q}, "limit": {strconv.Itoa(limit)}, "lang": {"en"}}
	if lat != nil && lng != nil {
		params.Set("lat", strconv.FormatFloat(*lat, 'f', 5, 64))
		params.Set("lon", strconv.FormatFloat(*lng, 'f', 5, 64))
	}
	res, err := p.do(ctx, "/api", params)
	if err != nil {
		return nil, err
	}
	out := make([]Place, 0, len(res.Features))
	for _, f := range res.Features {
		pr := f.Properties
		if !isNigeria(pr.Country, pr.CountryCode) || pr.OSMKey != "place" || !settlementTypes[pr.OSMValue] || len(f.Geometry.Coordinates) < 2 {
			continue
		}
		name := strings.TrimSpace(pr.Name)
		if name == "" {
			name = strings.TrimSpace(pr.City)
		}
		if name == "" {
			continue
		}
		area := ""
		for _, a := range []string{strings.TrimSpace(pr.City), strings.TrimSpace(pr.District), strings.TrimSpace(pr.County)} {
			if a == "" || strings.EqualFold(a, name) || strings.EqualFold(a, pr.State) {
				continue
			}
			area = a
			break
		}
		out = append(out, Place{
			Name: name, Area: area, State: strings.TrimSpace(pr.State),
			Lat: f.Geometry.Coordinates[1], Lng: f.Geometry.Coordinates[0],
		})
	}
	return out, nil
}

func (p *Photon) Reverse(ctx context.Context, lat, lng float64) (Place, error) {
	params := url.Values{
		"lat": {strconv.FormatFloat(lat, 'f', 5, 64)}, "lon": {strconv.FormatFloat(lng, 'f', 5, 64)},
		"lang": {"en"}, "limit": {"1"},
	}
	res, err := p.do(ctx, "/reverse", params)
	if err != nil || len(res.Features) == 0 {
		return Place{}, err
	}
	f := res.Features[0]
	pr := f.Properties
	city, district, county := strings.TrimSpace(pr.City), strings.TrimSpace(pr.District), strings.TrimSpace(pr.County)
	state := strings.TrimSpace(pr.State)
	// For "use my current location" the rider needs the town/city they are in,
	// not the nearest shop or street.
	name := city
	if name == "" {
		name = district
	}
	if name == "" {
		name = strings.TrimSpace(pr.Name)
	}
	area := ""
	for _, a := range []string{district, city, county} {
		if a == "" || strings.EqualFold(a, name) || strings.EqualFold(a, state) {
			continue
		}
		area = a
		break
	}
	pl := Place{Name: name, Area: area, State: state}
	if len(f.Geometry.Coordinates) >= 2 {
		pl.Lat, pl.Lng = f.Geometry.Coordinates[1], f.Geometry.Coordinates[0]
	}
	return pl, nil
}

// Service runs the two lookups (near the rider, and nationwide) and ranks
// places in the rider's state first.
type Service struct {
	g     Geocoder
	mu    sync.Mutex
	state map[string]string // rounded coordinates -> state name
}

func NewService(g Geocoder) *Service { return &Service{g: g, state: map[string]string{}} }

const (
	resultLimit = 10
	scopedLimit = 8
)

// Search finds places for q. With the rider's coordinates it runs one lookup
// biased to their area and one nationwide, then puts places in their state
// first, without duplicates.
func (s *Service) Search(ctx context.Context, q string, lat, lng *float64) ([]Place, error) {
	q = strings.TrimSpace(q)
	if len([]rune(q)) < 2 {
		return []Place{}, nil
	}
	var userState string
	if lat != nil && lng != nil {
		userState = s.stateAt(ctx, *lat, *lng)
	}
	var scoped, national []Place
	var scopedErr, nationalErr error
	var wg sync.WaitGroup
	if lat != nil && lng != nil {
		wg.Add(1)
		go func() {
			defer wg.Done()
			scoped, scopedErr = s.g.Search(ctx, q, scopedLimit, lat, lng)
		}()
	}
	wg.Add(1)
	go func() {
		defer wg.Done()
		national, nationalErr = s.g.Search(ctx, q, resultLimit, nil, nil)
	}()
	wg.Wait()
	if nationalErr != nil && scopedErr != nil {
		return nil, nationalErr
	}

	var inState, elsewhere []Place
	seen := map[string]bool{}
	add := func(list []Place) {
		for _, p := range list {
			key := fmt.Sprintf("%.3f,%.3f", p.Lat, p.Lng)
			if seen[key] {
				continue
			}
			seen[key] = true
			if userState != "" && sameState(p.State, userState) {
				inState = append(inState, p)
			} else {
				elsewhere = append(elsewhere, p)
			}
		}
	}
	add(scoped)
	add(national)
	out := append(inState, elsewhere...)
	if len(out) > resultLimit {
		out = out[:resultLimit]
	}
	return out, nil
}

// Reverse turns the rider's coordinates into the place they are in (town or
// city name, area and state) for the "Current location" shortcut.
func (s *Service) Reverse(ctx context.Context, lat, lng float64) (Place, error) {
	p, err := s.g.Reverse(ctx, lat, lng)
	if err != nil {
		return Place{}, err
	}
	p.Name, p.Area, p.State = strings.TrimSpace(p.Name), strings.TrimSpace(p.Area), strings.TrimSpace(p.State)
	return p, nil
}

// stateAt reverse-geocodes the rider's state and caches it per ~10 km cell.
func (s *Service) stateAt(ctx context.Context, lat, lng float64) string {
	key := fmt.Sprintf("%.1f,%.1f", lat, lng)
	s.mu.Lock()
	st, ok := s.state[key]
	s.mu.Unlock()
	if ok {
		return st
	}
	p, err := s.g.Reverse(ctx, lat, lng)
	if err != nil {
		return ""
	}
	st = strings.TrimSpace(p.State)
	s.mu.Lock()
	s.state[key] = st
	s.mu.Unlock()
	return st
}

func sameState(a, b string) bool {
	norm := func(v string) string {
		v = strings.TrimSpace(v)
		v = strings.TrimSuffix(v, " State")
		return strings.ToLower(strings.TrimSpace(v))
	}
	return a != "" && norm(a) == norm(b)
}
