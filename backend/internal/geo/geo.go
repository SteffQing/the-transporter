// Package geo finds towns, cities, areas, highways and landmarks for the
// rider's location search (Nigeria only). Places come from HeiGIT Pelias (the
// OpenRouteService key) plus an Overpass/OpenStreetMap pass for small OSM towns
// and junctions Pelias misses, or from a self-hosted Photon when
// GEOCODER_BASE_URL says so. When the rider's coordinates are known, places in
// their state are ranked first.
package geo

import (
	"context"
	"encoding/json"
	"errors"
	"fmt"
	"io"
	"net/http"
	"net/url"
	"sort"
	"strconv"
	"strings"
	"sync"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/breaker"
	"github.com/steffqing/the-transporter/backend/internal/platform/mapmode"
)

// Place is a town, city, area, road, junction or landmark the rider can search for.
type Place struct {
	Name  string  `json:"name"`            // "Lokoja", "Ganaja Junction"
	Area  string  `json:"area,omitempty"`  // nearby town/city/LGA when it adds context: "Lokoja"
	State string  `json:"state,omitempty"` // "Kogi"
	Kind  string  `json:"kind,omitempty"`  // "City", "Town", "Area", "Highway", "Road", "Junction", "Market", ...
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

// ErrUnavailable means no place source answered; handlers turn it into 503.
var ErrUnavailable = errors.New("place search is unavailable")

// photonDemoURL is komoot's shared Photon demo. It throttles/blocks app
// traffic (type-ahead bursts), so it isn't used even if copied into .env.
const photonDemoURL = "https://photon.komoot.io"

// NewGeocoder picks the place lookup: a self-hosted Photon when a Photon URL
// other than the public komoot demo is set, otherwise HeiGIT Pelias with the
// ORS key. Returns nil when neither is available.
// NewProvider selects the place provider independently from map tiles and routing.
func NewProvider(provider, googleAPIKey, orsAPIKey, photonBaseURL string) Geocoder {
	switch strings.ToLower(strings.TrimSpace(provider)) {
	case "google":
		if strings.TrimSpace(googleAPIKey) == "" {
			return nil
		}
		return NewGooglePlaces(googleAPIKey)
	case "photon":
		if strings.TrimSpace(photonBaseURL) == "" || strings.EqualFold(strings.TrimRight(strings.TrimSpace(photonBaseURL), "/"), photonDemoURL) {
			return nil
		}
		return NewPhoton(photonBaseURL)
	case "pelias", "openmap", "":
		return NewGeocoder(orsAPIKey, photonBaseURL)
	default:
		return nil
	}
}

func NewGeocoder(orsAPIKey, photonBaseURL string) Geocoder {
	base := strings.TrimRight(strings.TrimSpace(photonBaseURL), "/")
	if base != "" && !strings.EqualFold(base, photonDemoURL) {
		return NewPhoton(base)
	}
	if k := strings.TrimSpace(orsAPIKey); k != "" {
		return NewPelias(PeliasBaseURL, k)
	}
	return nil
}

// adminEnricher looks up the LGA/state around a point (Pelias reverse or
// Overpass is_in), used to give OSM place results their state.
type adminEnricher interface {
	adminAt(ctx context.Context, lat, lng float64) (area, state string, ok bool)
}

// OSMPlaces is the OpenStreetMap supplement to the main geocoder.
type OSMPlaces interface {
	Places(ctx context.Context, q string, lat, lng *float64, limit int) []Place
}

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

// nigeriaBBox (minLon,minLat,maxLon,maxLat) keeps Photon's results inside
// Nigeria. Without it worldwide matches fill the result limit and real
// Nigerian places (Jabi, Ganaja Junction) get pushed out.
const nigeriaBBox = "2.6,4.2,14.7,14.0"

var settlementKinds = map[string]string{
	"city": "City", "town": "Town", "village": "Village", "hamlet": "Village",
	"suburb": "Area", "neighbourhood": "Area", "quarter": "Area", "locality": "Area", "borough": "Area",
}

var roadKinds = map[string]string{
	"motorway": "Expressway", "motorway_link": "Expressway",
	"trunk": "Highway", "trunk_link": "Highway", "primary": "Highway", "primary_link": "Highway",
	"secondary": "Road", "secondary_link": "Road", "tertiary": "Road", "tertiary_link": "Road",
	"residential": "Road", "unclassified": "Road", "service": "Road", "living_street": "Road",
	"pedestrian": "Road", "track": "Road", "road": "Road",
}

// featureKinds names the non-settlement features worth offering in search:
// junctions, roads, bus stations, markets, landmarks. Settlements (place/*)
// are handled separately via settlementKinds.
var featureKinds = map[string]string{
	"junction/roundabout":       "Junction",
	"junction/circular":         "Junction",
	"highway/motorway_junction": "Junction",
	"highway/bus_stop":          "Bus stop",
	"amenity/bus_station":       "Bus station",
	"amenity/marketplace":       "Market",
	"amenity/fuel":              "Fuel station",
	"amenity/place_of_worship":  "Place of worship",
	"amenity/hospital":          "Hospital",
	"amenity/clinic":            "Hospital",
	"amenity/school":            "School",
	"amenity/college":           "School",
	"amenity/university":        "School",
	"amenity/police":            "Police station",
	"amenity/bank":              "Bank",
	"amenity/restaurant":        "Restaurant",
	"amenity/pharmacy":          "Pharmacy",
	"amenity/townhall":          "Town hall",
	"amenity/post_office":       "Post office",
	"amenity/parking":           "Parking",
	"leisure/stadium":           "Stadium",
	"leisure/park":              "Park",
	"leisure/sports_centre":     "Sports centre",
	"tourism/museum":            "Museum",
	"tourism/hotel":             "Hotel",
	"tourism/attraction":        "Attraction",
	"shop/mall":                 "Mall",
	"shop/supermarket":          "Supermarket",
	"railway/station":           "Train station",
	"aeroway/aerodrome":         "Airport",
	"aeroway/terminal":          "Airport terminal",
	"historic/castle":           "Historic site",
	"historic/monument":         "Historic site",
	"historic/memorial":         "Historic site",
	"historic/ruins":            "Historic site",
}

// kindFor labels a Photon feature. ok is false for features we don't offer
// (unnamed roads, rivers, buildings, administrative boundaries, ...).
func kindFor(osmKey, osmValue, name string) (string, bool) {
	switch osmKey {
	case "place":
		kind, ok := settlementKinds[osmValue]
		return kind, ok
	case "highway":
		if kind, ok := roadKinds[osmValue]; ok {
			return kind, name != ""
		}
	}
	if name == "" {
		return "", false
	}
	if kind, ok := featureKinds[osmKey+"/"+osmValue]; ok {
		return kind, true
	}
	return "", false
}

func isNigeria(country, code string) bool {
	return strings.EqualFold(strings.TrimSpace(code), "NG") ||
		strings.EqualFold(strings.TrimSpace(country), "Nigeria")
}

func (p *Photon) Search(ctx context.Context, q string, limit int, lat, lng *float64) ([]Place, error) {
	params := url.Values{"q": {q}, "limit": {strconv.Itoa(limit)}, "lang": {"en"}, "bbox": {nigeriaBBox}}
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
		if !isNigeria(pr.Country, pr.CountryCode) || len(f.Geometry.Coordinates) < 2 {
			continue
		}
		name := strings.TrimSpace(pr.Name)
		if name == "" && pr.OSMKey == "place" {
			name = strings.TrimSpace(pr.City)
		}
		kind, ok := kindFor(pr.OSMKey, pr.OSMValue, name)
		if !ok || name == "" {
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
			Name: name, Area: area, State: strings.TrimSpace(pr.State), Kind: kind,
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

// Service runs the lookups (near the rider, nationwide and the OpenStreetMap
// supplement), ranks places in the rider's state first and keeps the whole
// search within a few seconds so a slow upstream can't hang the request.
type Service struct {
	g     Geocoder
	osm   OSMPlaces
	mu    sync.Mutex
	state map[string]string // rounded coordinates -> state name

	// Google first, with a fallback. Set by SetFallback; when br is nil, g is
	// used alone, as before.
	fb Geocoder         // answers when g (Google) is down, and for X-Map: open
	br *breaker.Breaker // guards g
}

func NewService(g Geocoder, osm OSMPlaces) *Service {
	return &Service{g: g, osm: osm, state: map[string]string{}}
}

// SetFallback makes g the first choice, guarded by br, and fb the answer when
// g is down or the request asks for open results (X-Map: open). fb may be nil:
// then there is nothing to fall back to and g's errors reach the caller.
func (s *Service) SetFallback(fb Geocoder, br *breaker.Breaker) *Service {
	s.fb, s.br = fb, br
	return s
}

// GoogleAvailable reports whether the app may show Google results: Google is
// the first choice and its breaker is closed or half-open.
func (s *Service) GoogleAvailable() bool { return s.br != nil && s.g != nil && s.br.Available() }

// googleTimeout caps one Google call so a slow Google leaves time for the
// fallback within the app's own timeout. A variable so tests can shorten it.
var googleTimeout = 2500 * time.Millisecond

// guarded sends every call to the first-choice provider through its breaker.
type guarded struct {
	inner   Geocoder
	br      *breaker.Breaker
	timeout time.Duration
}

func (g guarded) SinglePassSearch() bool {
	sp, ok := g.inner.(interface{ SinglePassSearch() bool })
	return ok && sp.SinglePassSearch()
}

func (g guarded) Search(ctx context.Context, q string, limit int, lat, lng *float64) (out []Place, err error) {
	err = g.br.Call(func() error {
		cctx, cancel := context.WithTimeout(ctx, g.timeout)
		defer cancel()
		var err error
		out, err = g.inner.Search(cctx, q, limit, lat, lng)
		return err
	})
	return out, err
}

func (g guarded) Reverse(ctx context.Context, lat, lng float64) (out Place, err error) {
	err = g.br.Call(func() error {
		cctx, cancel := context.WithTimeout(ctx, g.timeout)
		defer cancel()
		var err error
		out, err = g.inner.Reverse(cctx, lat, lng)
		return err
	})
	return out, err
}

const (
	resultLimit   = 10
	scopedLimit   = 8
	osmLimit      = 4
	stateTimeout  = 1500 * time.Millisecond
	enrichTimeout = 1500 * time.Millisecond
)

// searchTimeout caps the whole lookup so a hanging upstream can't hold the
// request open past the app's 10s timeout. A variable so tests can shorten it.
var searchTimeout = 4500 * time.Millisecond

// Search finds places for q. With the rider's coordinates it runs a lookup
// biased to their area, a nationwide lookup and an OSM pass together, then
// puts places in their state first, without duplicates. One failing lookup
// doesn't sink the search; only when nothing answers is ErrUnavailable
// returned.
func (s *Service) Search(ctx context.Context, q string, lat, lng *float64) ([]Place, error) {
	q = strings.TrimSpace(q)
	if len([]rune(q)) < 2 {
		return []Place{}, nil
	}
	if s.br == nil {
		places, _, err := s.search(ctx, s.g, q, lat, lng)
		return places, err
	}
	// Google first. The open providers answer when the request asks for them
	// (the app is showing the open map), while Google's breaker is open, and
	// when Google fails in the middle of this request.
	if mapmode.Open(ctx) || !s.br.Available() {
		places, _, err := s.search(ctx, s.fb, q, lat, lng)
		return places, err
	}
	places, firstErr, err := s.search(ctx, guarded{s.g, s.br, googleTimeout}, q, lat, lng)
	if firstErr == nil || s.fb == nil || breaker.Canceled(firstErr) {
		return places, err
	}
	places, _, err = s.search(ctx, s.fb, q, lat, lng)
	return places, err
}

// search runs one search with g as the main lookup (nil: the OSM pass alone).
// firstErr is g's own error when g failed, even if the OSM pass still found
// places, so the caller can try the fallback.
func (s *Service) search(ctx context.Context, g Geocoder, q string, lat, lng *float64) (places []Place, firstErr, err error) {
	if g == nil && s.osm == nil {
		return nil, nil, ErrUnavailable
	}
	searchCtx, cancel := context.WithTimeout(ctx, searchTimeout)
	defer cancel()

	var (
		scoped, national, osm  []Place
		scopedErr, nationalErr error
		userState              string
		wg                     sync.WaitGroup
	)
	singlePass := false
	if sp, ok := g.(interface{ SinglePassSearch() bool }); ok {
		singlePass = sp.SinglePassSearch()
	}
	if g != nil && !singlePass && lat != nil && lng != nil {
		wg.Add(1)
		go func() {
			defer wg.Done()
			scoped, scopedErr = g.Search(searchCtx, q, scopedLimit, lat, lng)
		}()
	}
	if g != nil {
		wg.Add(1)
		go func() {
			defer wg.Done()
			if singlePass {
				national, nationalErr = g.Search(searchCtx, q, resultLimit, nil, nil)
			} else {
				national, nationalErr = g.Search(searchCtx, q, resultLimit, nil, nil)
			}
		}()
	}
	if s.osm != nil {
		wg.Add(1)
		go func() {
			defer wg.Done()
			osm = s.osm.Places(searchCtx, q, lat, lng, osmLimit)
		}()
	}
	if lat != nil && lng != nil && g != nil && !singlePass {
		wg.Add(1)
		go func() {
			defer wg.Done()
			stateCtx, cancelState := context.WithTimeout(ctx, stateTimeout)
			defer cancelState()
			userState = s.stateAt(stateCtx, g, *lat, *lng)
		}()
	}
	wg.Wait()

	if g != nil && nationalErr != nil && (singlePass || scopedErr != nil) && len(osm) == 0 {
		return nil, nationalErr, fmt.Errorf("%w: %w", ErrUnavailable, errors.Join(scopedErr, nationalErr))
	}
	// Give the first OSM hit its LGA/state so it ranks with the Pelias places.
	if len(osm) > 0 {
		if en, ok := s.enricher(g); ok {
			enrichCtx, cancelEnrich := context.WithTimeout(ctx, enrichTimeout)
			if area, state, ok := en.adminAt(enrichCtx, osm[0].Lat, osm[0].Lng); ok {
				if osm[0].State == "" {
					osm[0].State = state
				}
				if osm[0].Area == "" {
					osm[0].Area = area
				}
			}
			cancelEnrich()
		}
	}

	var inState, elsewhere []Place
	seenKey := map[string]bool{}
	seenName := map[string]string{} // lowercase name -> state of the kept one
	add := func(list []Place) {
		for _, p := range list {
			key := fmt.Sprintf("%.3f,%.3f", p.Lat, p.Lng)
			if seenKey[key] {
				continue
			}
			nameKey := strings.ToLower(strings.TrimSpace(p.Name))
			if prevState, ok := seenName[nameKey]; ok && nameKey != "" &&
				(prevState == "" || p.State == "" || strings.EqualFold(prevState, p.State)) {
				continue
			}
			seenKey[key] = true
			if _, ok := seenName[nameKey]; !ok && nameKey != "" {
				seenName[nameKey] = p.State
			}
			if userState != "" && sameState(p.State, userState) {
				inState = append(inState, p)
			} else {
				elsewhere = append(elsewhere, p)
			}
		}
	}
	// Exact-prefix OSM places (towns, junctions) go before the nationwide
	// Pelias list so a junction next to the rider isn't buried by far towns.
	add(scoped)
	add(osm)
	add(national)
	// Inside each group an exact name match wins, then towns/areas before
	// junctions and roads, and those before landmarks ("Jabi" before
	// "Jabilamba check point").
	rank := func(list []Place) {
		sort.SliceStable(list, func(i, j int) bool {
			a, b := list[i], list[j]
			ae := strings.EqualFold(strings.TrimSpace(a.Name), q)
			be := strings.EqualFold(strings.TrimSpace(b.Name), q)
			if ae != be {
				return ae
			}
			return kindRank(a.Kind) < kindRank(b.Kind)
		})
	}
	rank(inState)
	rank(elsewhere)
	// Never nil: an empty search must encode as {"results":[]}, not null
	// (the app fails to decode null into its list).
	out := make([]Place, 0, len(inState)+len(elsewhere))
	out = append(out, inState...)
	out = append(out, elsewhere...)
	if len(out) > resultLimit {
		out = out[:resultLimit]
	}
	return out, nationalErr, nil
}

// kindRank orders result groups: settlements first, then junctions, roads and
// other landmarks.
func kindRank(kind string) int {
	switch kind {
	case "City", "Town", "Village", "Area":
		return 0
	case "Junction":
		return 1
	case "Highway", "Expressway", "Road":
		return 2
	case "", "Landmark":
		return 4 // untyped places last
	}
	return 3
}

func (s *Service) enricher(g Geocoder) (adminEnricher, bool) {
	if en, ok := g.(adminEnricher); ok {
		return en, true
	}
	if en, ok := s.osm.(adminEnricher); ok {
		return en, true
	}
	return nil, false
}

// Reverse turns the rider's coordinates into the place they are in (town or
// city name, area and state) for the "Current location" shortcut.
func (s *Service) Reverse(ctx context.Context, lat, lng float64) (Place, error) {
	g := s.g
	if s.br != nil {
		// Same rules as Search: open results when asked or while Google is down.
		if mapmode.Open(ctx) || !s.br.Available() {
			g = s.fb
		} else if s.fb != nil {
			p, err := s.reverseWith(ctx, guarded{s.g, s.br, googleTimeout}, lat, lng)
			if err == nil || breaker.Canceled(err) {
				return p, err
			}
			g = s.fb
		} else {
			g = guarded{s.g, s.br, googleTimeout}
		}
	}
	return s.reverseWith(ctx, g, lat, lng)
}

func (s *Service) reverseWith(ctx context.Context, g Geocoder, lat, lng float64) (Place, error) {
	if g == nil {
		return Place{}, ErrUnavailable
	}
	rctx, cancel := context.WithTimeout(ctx, searchTimeout)
	defer cancel()
	p, err := g.Reverse(rctx, lat, lng)
	if err != nil {
		return Place{}, fmt.Errorf("%w: %w", ErrUnavailable, err)
	}
	p.Name, p.Area, p.State = strings.TrimSpace(p.Name), strings.TrimSpace(p.Area), strings.TrimSpace(p.State)
	return p, nil
}

// stateAt reverse-geocodes the rider's state and caches it per ~10 km cell.
func (s *Service) stateAt(ctx context.Context, g Geocoder, lat, lng float64) string {
	key := fmt.Sprintf("%.1f,%.1f", lat, lng)
	s.mu.Lock()
	st, ok := s.state[key]
	s.mu.Unlock()
	if ok {
		return st
	}
	p, err := g.Reverse(ctx, lat, lng)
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
