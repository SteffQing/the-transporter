package geo

import (
	"context"
	"errors"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

type fakeGeocoder struct {
	mu               sync.Mutex
	scoped, national []Place
	reverse          Place
	reverseErr       error
	searchErr        error
	calls            []string // "bias" or "national"
	queries          []string
	reverses         int
}

func (f *fakeGeocoder) Search(_ context.Context, q string, _ int, lat, lng *float64) ([]Place, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.queries = append(f.queries, q)
	if lat != nil && lng != nil {
		f.calls = append(f.calls, "bias")
	} else {
		f.calls = append(f.calls, "national")
	}
	if f.searchErr != nil {
		return nil, f.searchErr
	}
	if lat != nil && lng != nil {
		return f.scoped, nil
	}
	return f.national, nil
}

func (f *fakeGeocoder) Reverse(context.Context, float64, float64) (Place, error) {
	f.mu.Lock()
	defer f.mu.Unlock()
	f.reverses++
	return f.reverse, f.reverseErr
}

func ptr(v float64) *float64 { return &v }

func TestSearchRanksRiderStateFirstAndSkipsDuplicates(t *testing.T) {
	lokoja := Place{Name: "Lokoja", State: "Kogi", Lat: 7.8023, Lng: 6.7429}
	okene := Place{Name: "Okene", State: "Kogi", Lat: 7.552, Lng: 6.236}
	abuja := Place{Name: "Abuja", State: "FCT", Lat: 9.0765, Lng: 7.3986}
	lagos := Place{Name: "Lagos", State: "Lagos", Lat: 6.5244, Lng: 3.3792}
	g := &fakeGeocoder{
		reverse:  Place{State: "Kogi"},
		scoped:   []Place{okene, lokoja},
		national: []Place{lokoja, abuja, okene, lagos},
	}
	svc := NewService(g, nil)
	got, err := svc.Search(context.Background(), "  ok  ", ptr(7.8), ptr(6.74))
	if err != nil {
		t.Fatal(err)
	}
	if len(g.calls) != 2 {
		t.Fatalf("calls = %v, want one biased and one nationwide lookup", g.calls)
	}
	var names []string
	for _, p := range got {
		names = append(names, p.Name)
	}
	want := []string{"Okene", "Lokoja", "Abuja", "Lagos"}
	if len(names) != len(want) {
		t.Fatalf("names = %v, want %v", names, want)
	}
	for i := range want {
		if names[i] != want[i] {
			t.Fatalf("names = %v, want %v", names, want)
		}
	}
	if g.queries[0] != "ok" {
		t.Fatalf("query = %q, want trimmed", g.queries[0])
	}
}

func TestSearchWithoutLocationOnlyGoesNationwide(t *testing.T) {
	g := &fakeGeocoder{national: []Place{{Name: "Abuja", State: "FCT"}}}
	got, err := NewService(g, nil).Search(context.Background(), "abuja", nil, nil)
	if err != nil || len(got) != 1 {
		t.Fatalf("got %v, %v", got, err)
	}
	if len(g.calls) != 1 || g.calls[0] != "national" || g.reverses != 0 {
		t.Fatalf("calls = %v reverses = %d, want one nationwide lookup and no reverse", g.calls, g.reverses)
	}
}

func TestSearchShortQueryDoesNothing(t *testing.T) {
	g := &fakeGeocoder{}
	got, err := NewService(g, nil).Search(context.Background(), " l ", ptr(7.8), ptr(6.7))
	if err != nil || len(got) != 0 || len(g.calls) != 0 {
		t.Fatalf("got %v, %v, calls %v", got, err, g.calls)
	}
}

func TestSearchSurvivesFailedReverse(t *testing.T) {
	g := &fakeGeocoder{reverseErr: context.DeadlineExceeded, national: []Place{{Name: "Lokoja", State: "Kogi"}}}
	got, err := NewService(g, nil).Search(context.Background(), "lok", ptr(7.8), ptr(6.74))
	if err != nil || len(got) != 1 {
		t.Fatalf("got %v, %v", got, err)
	}
}

func TestStateLookupIsCached(t *testing.T) {
	g := &fakeGeocoder{reverse: Place{State: "Kogi"}, national: []Place{{Name: "Lokoja"}}}
	svc := NewService(g, nil)
	for i := 0; i < 3; i++ {
		if _, err := svc.Search(context.Background(), "lok", ptr(7.81), ptr(6.74)); err != nil {
			t.Fatal(err)
		}
	}
	if g.reverses != 1 {
		t.Fatalf("reverse calls = %d, want 1", g.reverses)
	}
}

func TestPhotonParsesNigerianSettlements(t *testing.T) {
	var sawQuery string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		sawQuery = r.URL.RawQuery
		w.Header().Set("Content-Type", "application/json")
		switch r.URL.Path {
		case "/api":
			_, _ = w.Write([]byte(`{"features":[
				{"geometry":{"coordinates":[6.7429,7.8023]},"properties":{"name":"Lokoja","city":"Lokoja","state":"Kogi","country":"Nigeria","countrycode":"NG","osm_key":"place","osm_value":"city"}},
				{"geometry":{"coordinates":[6.99,7.81]},"properties":{"name":"Ganaja","city":"Lokoja","state":"Kogi","country":"Nigeria","countrycode":"NG","osm_key":"place","osm_value":"suburb"}},
				{"geometry":{"coordinates":[6.726,7.7928]},"properties":{"name":"Ganaja Junction","city":"Lokoja","state":"Kogi","country":"Nigeria","countrycode":"NG","osm_key":"junction","osm_value":"roundabout"}},
				{"geometry":{"coordinates":[6.765,7.724]},"properties":{"name":"Lokoja-Otukpo Road","city":"Icheu","state":"Kogi","country":"Nigeria","countrycode":"NG","osm_key":"highway","osm_value":"trunk"}},
				{"geometry":{"coordinates":[6.74,7.81]},"properties":{"name":"Old Market","city":"Lokoja","state":"Kogi","country":"Nigeria","countrycode":"NG","osm_key":"amenity","osm_value":"marketplace"}},
				{"geometry":{"coordinates":[6.75,7.80]},"properties":{"city":"Lokoja","state":"Kogi","country":"Nigeria","countrycode":"NG","osm_key":"highway","osm_value":"residential"}},
				{"geometry":{"coordinates":[7.39,9.07]},"properties":{"name":"Abuja","state":"FCT","country":"Nigeria","countrycode":"NG","osm_key":"boundary","osm_value":"administrative"}},
				{"geometry":{"coordinates":[2.35,48.85]},"properties":{"name":"Paris","state":"Ile-de-France","country":"France","countrycode":"FR","osm_key":"place","osm_value":"city"}}
			]}`))
		case "/reverse":
			_, _ = w.Write([]byte(`{"features":[{"geometry":{"coordinates":[6.74,7.80]},"properties":{"city":"Lokoja","state":"Kogi","country":"Nigeria","countrycode":"NG"}}]}`))
		default:
			http.NotFound(w, r)
		}
	}))
	defer srv.Close()
	p := NewPhoton(srv.URL)

	got, err := p.Search(context.Background(), "lok", 5, ptr(7.8), ptr(6.74))
	if err != nil {
		t.Fatal(err)
	}
	if len(got) != 5 {
		t.Fatalf("got %+v, want Lokoja, Ganaja, Ganaja Junction, Lokoja-Otukpo Road and Old Market", got)
	}
	if got[0].Name != "Lokoja" || got[0].State != "Kogi" || got[0].Area != "" || got[0].Kind != "City" {
		t.Fatalf("lokoja = %+v", got[0])
	}
	if got[1].Name != "Ganaja" || got[1].Area != "Lokoja" || got[1].Kind != "Area" {
		t.Fatalf("ganaja = %+v", got[1])
	}
	if got[2].Name != "Ganaja Junction" || got[2].Area != "Lokoja" || got[2].Kind != "Junction" {
		t.Fatalf("ganaja junction = %+v", got[2])
	}
	if got[3].Name != "Lokoja-Otukpo Road" || got[3].Area != "Icheu" || got[3].Kind != "Highway" {
		t.Fatalf("road = %+v", got[3])
	}
	if got[4].Name != "Old Market" || got[4].Kind != "Market" {
		t.Fatalf("market = %+v", got[4])
	}
	if got[0].Lat != 7.8023 || got[0].Lng != 6.7429 {
		t.Fatalf("coords = %v,%v", got[0].Lat, got[0].Lng)
	}
	if !strings.Contains(sawQuery, "lat=7.80000") || !strings.Contains(sawQuery, "bbox=2.6%2C4.2%2C14.7%2C14") {
		t.Fatalf("biased search query = %q", sawQuery)
	}
	rev, err := p.Reverse(context.Background(), 7.8, 6.74)
	if err != nil || rev.State != "Kogi" || rev.Name != "Lokoja" {
		t.Fatalf("reverse = %+v, %v", rev, err)
	}
}

func TestReverseReturnsTheTownForCurrentLocation(t *testing.T) {
	g := &fakeGeocoder{reverse: Place{Name: " Lokoja ", Area: "Kogi", State: " Kogi "}}
	got, err := NewService(g, nil).Reverse(context.Background(), 7.8, 6.74)
	if err != nil {
		t.Fatal(err)
	}
	if got.Name != "Lokoja" || got.State != "Kogi" {
		t.Fatalf("reverse = %+v", got)
	}
}

// ---- HeiGIT Pelias ---------------------------------------------------------

func TestPeliasSearchParsesAutocompleteResults(t *testing.T) {
	var sawPath, sawAuth, sawQuery string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		sawPath, sawAuth, sawQuery = r.URL.Path, r.Header.Get("Authorization"), r.URL.RawQuery
		_, _ = w.Write([]byte(`{"features":[
			{"geometry":{"coordinates":[6.729002,7.778719]},"properties":{"layer":"locality","source":"whosonfirst","name":"Lokoja","locality":"Lokoja","county":"Lokoja","region":"Kogi","country":"Nigeria","country_a":"NGA"}},
			{"geometry":{"coordinates":[6.748856,7.815302]},"properties":{"layer":"venue","source":"openstreetmap","name":"Old Market","locality":"Lokoja","county":"Lokoja","region":"Kogi","country":"Nigeria","country_a":"NGA"}},
			{"geometry":{"coordinates":[6.765,7.824]},"properties":{"layer":"street","source":"openstreetmap","name":"Lokoja-Otukpo Road","county":"Bassa","region":"Kogi","country_a":"NGA"}},
			{"geometry":{"coordinates":[6.616886,7.821959]},"properties":{"layer":"street","source":"openstreetmap","name":"Okene Abuja Expressway","region":"Kogi","country_a":"NGA"}},
			{"geometry":{"coordinates":[7.39,9.07]},"properties":{"layer":"county","source":"whosonfirst","name":"Abuja Municipal Area Council (AMAC)","region":"FCT","country_a":"NGA"}},
			{"geometry":{"coordinates":[2.35,48.85]},"properties":{"layer":"locality","source":"geonames","name":"Paris","region":"Ile-de-France","country":"France","country_a":"FRA"}}
		]}`))
	}))
	defer srv.Close()

	p := NewPelias(srv.URL, "ors-key")
	got, err := p.Search(context.Background(), "lok", 8, ptr(7.82), ptr(6.61))
	if err != nil {
		t.Fatal(err)
	}
	if sawPath != "/autocomplete" || sawAuth != "ors-key" {
		t.Fatalf("path = %q auth = %q", sawPath, sawAuth)
	}
	for _, want := range []string{"text=lok", "boundary.country=NGA", "focus.point.lat=7.82000", "focus.point.lon=6.61000"} {
		if !strings.Contains(sawQuery, want) {
			t.Fatalf("query %q missing %q", sawQuery, want)
		}
	}
	if len(got) != 4 {
		t.Fatalf("got %+v, want Lokoja, Old Market, Lokoja-Otukpo Road and Okene Abuja Expressway", got)
	}
	if got[0].Name != "Lokoja" || got[0].Area != "" || got[0].State != "Kogi" || got[0].Kind != "Town" || got[0].Lat != 7.778719 || got[0].Lng != 6.729002 {
		t.Fatalf("lokoja = %+v", got[0])
	}
	if got[1].Name != "Old Market" || got[1].Area != "Lokoja" || got[1].Kind != "Market" {
		t.Fatalf("market = %+v", got[1])
	}
	if got[2].Name != "Lokoja-Otukpo Road" || got[2].Area != "Bassa" || got[2].Kind != "Road" {
		t.Fatalf("road = %+v", got[2])
	}
	if got[3].Name != "Okene Abuja Expressway" || got[3].Kind != "Highway" || got[3].Area != "" {
		t.Fatalf("expressway = %+v", got[3])
	}
}

func TestPeliasSearchWithoutCoordinatesHasNoFocusPoint(t *testing.T) {
	var sawQuery string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		sawQuery = r.URL.RawQuery
		_, _ = w.Write([]byte(`{"features":[]}`))
	}))
	defer srv.Close()
	if _, err := NewPelias(srv.URL, "k").Search(context.Background(), "zariagi", 10, nil, nil); err != nil {
		t.Fatal(err)
	}
	if strings.Contains(sawQuery, "focus.point") {
		t.Fatalf("query = %q, want no focus.point", sawQuery)
	}
}

func TestPeliasReverseReadsTheTownFromLocality(t *testing.T) {
	var sawPath, sawQuery string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		sawPath, sawQuery = r.URL.Path, r.URL.RawQuery
		_, _ = w.Write([]byte(`{"features":[
			{"geometry":{"coordinates":[6.743834,7.801736]},"properties":{"layer":"venue","name":"Post Office","locality":"Lokoja","county":"Lokoja","region":"Kogi"}},
			{"geometry":{"coordinates":[6.741442,7.802597]},"properties":{"layer":"street","name":"Wallace Street","locality":"Lokoja","region":"Kogi"}}
		]}`))
	}))
	defer srv.Close()
	got, err := NewPelias(srv.URL, "k").Reverse(context.Background(), 7.8023, 6.7429)
	if err != nil {
		t.Fatal(err)
	}
	if sawPath != "/reverse" || !strings.Contains(sawQuery, "point.lat=7.80230") || !strings.Contains(sawQuery, "point.lon=6.74290") {
		t.Fatalf("path = %q query = %q", sawPath, sawQuery)
	}
	if got.Name != "Lokoja" || got.State != "Kogi" || got.Kind != "Town" || got.Lat != 7.8023 || got.Lng != 6.7429 {
		t.Fatalf("reverse = %+v", got)
	}
}

func TestPeliasReverseFallsBackToTheLGAWhenThereIsNoLocality(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_, _ = w.Write([]byte(`{"features":[
			{"geometry":{"coordinates":[6.228897,8.100086]},"properties":{"layer":"county","name":"Kabba/Bunu","county":"Kabba/Bunu","region":"Kogi"}}
		]}`))
	}))
	defer srv.Close()
	got, err := NewPelias(srv.URL, "k").Reverse(context.Background(), 7.8287, 6.0731)
	if err != nil {
		t.Fatal(err)
	}
	if got.Name != "Kabba/Bunu" || got.State != "Kogi" || got.Kind != "Area" {
		t.Fatalf("reverse = %+v", got)
	}
}

func TestPeliasAdminAtReadsStateAndLGACounty(t *testing.T) {
	var sawQuery string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		sawQuery = r.URL.RawQuery
		_, _ = w.Write([]byte(`{"features":[
			{"geometry":{"coordinates":[6.616886,7.821959]},"properties":{"layer":"street","name":"Okene Abuja Expressway","county":"Adavi","region":"Kogi"}}
		]}`))
	}))
	defer srv.Close()
	area, state, ok := NewPelias(srv.URL, "k").adminAt(context.Background(), 7.8123073, 6.6392983)
	if !ok || area != "Adavi" || state != "Kogi" {
		t.Fatalf("adminAt = %q, %q, %v", area, state, ok)
	}
	if !strings.Contains(sawQuery, "/reverse") && !strings.Contains(sawQuery, "size=4") {
		t.Fatalf("query = %q", sawQuery)
	}
}

func TestPeliasErrorsSurface(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusTooManyRequests)
	}))
	defer srv.Close()
	p := NewPelias(srv.URL, "k")
	if _, err := p.Search(context.Background(), "lok", 5, nil, nil); err == nil {
		t.Fatal("want an error on 429")
	}
	if _, err := p.Reverse(context.Background(), 7.8, 6.7); err == nil {
		t.Fatal("want an error on 429")
	}
	if _, _, ok := p.adminAt(context.Background(), 7.8, 6.7); ok {
		t.Fatal("adminAt should fail quietly")
	}
}

func TestVenueKindLabels(t *testing.T) {
	cases := map[string]string{
		"Jabi Lake Mall":                       "Mall",
		"Old Market":                           "Market",
		"Old Market Primary Healthcare Center": "Hospital",
		"Lokoja Central Masjid":                "Place of worship",
		"Jabi Central Bus Station":             "Bus station",
		"General Hospital Minna":               "Hospital",
		"University of Abuja":                  "School",
		"Minna Airport":                        "Airport",
		"Lokoja International Stadium":         "Stadium",
		"Random Plaza":                         "Landmark",
	}
	for name, want := range cases {
		if got := venueKind(name); got != want {
			t.Errorf("venueKind(%q) = %q, want %q", name, got, want)
		}
	}
}

func TestNewGeocoderPicksASource(t *testing.T) {
	if NewGeocoder("", "") != nil {
		t.Fatal("no key and no Photon URL should mean no geocoder")
	}
	// The public komoot demo is throttled/blocked and must not be picked.
	if NewGeocoder("", "https://photon.komoot.io") != nil {
		t.Fatal("public photon demo should be ignored")
	}
	withKey, ok := NewGeocoder("ors-key", "").(*Pelias)
	if !ok || withKey.APIKey != "ors-key" || withKey.BaseURL != PeliasBaseURL {
		t.Fatalf("geocoder = %#v, want Pelias with the ORS key", withKey)
	}
	if _, ok := NewGeocoder("ors-key", "https://photon.komoot.io/").(*Pelias); !ok {
		t.Fatal("demo Photon URL should fall back to Pelias")
	}
	selfHosted, ok := NewGeocoder("ors-key", "http://localhost:2322/").(*Photon)
	if !ok || selfHosted.BaseURL != "http://localhost:2322" {
		t.Fatalf("geocoder = %#v, want self-hosted Photon", selfHosted)
	}
}

// ---- Overpass OSM places ---------------------------------------------------

func TestOverpassPlacesFindsOSMTownsAndJunctions(t *testing.T) {
	var sawData string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_ = r.ParseForm()
		sawData = r.PostForm.Get("data")
		_, _ = w.Write([]byte(`{"elements":[
			{"type":"node","lat":11.1134917,"lon":7.7188449,"tags":{"name":"Zaria","place":"city"}},
			{"type":"node","lat":7.8123073,"lon":6.6392983,"tags":{"name":"Zariagi","place":"town"}},
			{"type":"node","lat":13.3044691,"lon":7.5811258,"tags":{"name":"Zari","place":"village"}},
			{"type":"way","tags":{"name":"Zari Way","place":"village"}}
		]}`))
	}))
	defer srv.Close()
	o := NewOverpass(srv.URL)
	o.Client = srv.Client()

	got := o.Places(context.Background(), "zari", ptr(7.8215), ptr(6.617893), 2)
	for _, want := range []string{`node["place"~`, `node["junction"]`, `["name"~"^zari",i]`, `(4.2,2.6,14.0,14.7)`} {
		if !strings.Contains(sawData, want) {
			t.Fatalf("overpass query %q missing %q", sawData, want)
		}
	}
	// Nearest to the rider first: Zariagi (about 2.5 km), then Zaria.
	if len(got) != 2 || got[0].Name != "Zariagi" || got[0].Kind != "Town" || got[1].Name != "Zaria" || got[1].Kind != "City" {
		t.Fatalf("got %+v, want Zariagi (Town) then Zaria (City)", got)
	}
	if got[0].Lat != 7.8123073 || got[0].Lng != 6.6392983 {
		t.Fatalf("coords = %v,%v", got[0].Lat, got[0].Lng)
	}

	// Without a location: exact match first, then shorter names.
	all := o.Places(context.Background(), "zari", nil, nil, 4)
	var names []string
	for _, p := range all {
		names = append(names, p.Name)
	}
	if strings.Join(names, ",") != "Zari,Zaria,Zariagi" {
		t.Fatalf("order = %v, want Zari,Zaria,Zariagi", names)
	}
}

func TestOverpassPlacesFindsRoundaboutJunctions(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_, _ = w.Write([]byte(`{"elements":[
			{"type":"node","lat":7.7927938,"lon":6.7260855,"tags":{"name":"Ganaja Junction","junction":"roundabout"}}
		]}`))
	}))
	defer srv.Close()
	o := NewOverpass(srv.URL)
	o.Client = srv.Client()
	got := o.Places(context.Background(), "ganaja", nil, nil, 4)
	if len(got) != 1 || got[0].Name != "Ganaja Junction" || got[0].Kind != "Junction" {
		t.Fatalf("got %+v", got)
	}
}

func TestOverpassPlacesFailsQuietly(t *testing.T) {
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		w.WriteHeader(http.StatusBadGateway)
	}))
	defer srv.Close()
	o := NewOverpass(srv.URL)
	o.Client = srv.Client()
	if got := o.Places(context.Background(), "zari", nil, nil, 4); len(got) != 0 {
		t.Fatalf("got %+v, want none on upstream failure", got)
	}
}

func TestOverpassNameRegexStripsMetacharacters(t *testing.T) {
	if got := overpassNameRegex(` za"ri#agi.* `); got != `zariagi\.\*` {
		t.Fatalf("regex = %q", got)
	}
	if got := overpassNameRegex(`"""`); got != "" {
		t.Fatalf("regex = %q, want empty", got)
	}
	long := strings.Repeat("a", 60)
	if got := overpassNameRegex(long); len(got) != 40 {
		t.Fatalf("long regex len = %d, want 40", len(got))
	}
}

func TestOverpassAdminAtReadsStateAndLGA(t *testing.T) {
	var sawData string
	srv := httptest.NewServer(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
		_ = r.ParseForm()
		sawData = r.PostForm.Get("data")
		_, _ = w.Write([]byte(`{"elements":[
			{"type":"area","tags":{"boundary":"administrative","admin_level":"2","name":"Nigeria"}},
			{"type":"area","tags":{"boundary":"administrative","admin_level":"4","name":"Kogi"}},
			{"type":"area","tags":{"boundary":"administrative","admin_level":"6","name":"Lokoja"}},
			{"type":"area","tags":{"boundary":"timezone","name":"UTC+01:00"}}
		]}`))
	}))
	defer srv.Close()
	o := NewOverpass(srv.URL)
	o.Client = srv.Client()
	area, state, ok := o.adminAt(context.Background(), 7.7927938, 6.7260855)
	if !ok || area != "Lokoja" || state != "Kogi" {
		t.Fatalf("adminAt = %q, %q, %v", area, state, ok)
	}
	if !strings.Contains(sawData, "is_in(7.792794,6.726085)") {
		t.Fatalf("query = %q", sawData)
	}
}

// ---- Service: merging, ranking, failures -----------------------------------

type fakeOSM struct {
	places     []Place
	area       string
	state      string
	adminCalls int
}

func (f *fakeOSM) Places(context.Context, string, *float64, *float64, int) []Place { return f.places }

func (f *fakeOSM) adminAt(context.Context, float64, float64) (string, string, bool) {
	f.adminCalls++
	if f.state == "" {
		return "", "", false
	}
	return f.area, f.state, true
}

func TestSearchAddsEnrichedOSMPlacesAndRanksThemInStateFirst(t *testing.T) {
	g := &fakeGeocoder{
		reverse:  Place{State: "Kogi"},
		scoped:   []Place{{Name: "Ganajayi", State: "Sokoto", Kind: "Village", Lat: 13.19, Lng: 5.03}},
		national: []Place{{Name: "Ganajayi", State: "Sokoto", Kind: "Village", Lat: 13.19, Lng: 5.03}},
	}
	osm := &fakeOSM{
		places: []Place{{Name: "Ganaja Junction", Kind: "Junction", Lat: 7.7927938, Lng: 6.7260855}},
		area:   "Lokoja", state: "Kogi",
	}
	got, err := NewService(g, osm).Search(context.Background(), "ganaja", ptr(7.82), ptr(6.61))
	if err != nil {
		t.Fatal(err)
	}
	if len(got) != 2 {
		t.Fatalf("got %+v, want Ganaja Junction and Ganajayi", got)
	}
	if got[0].Name != "Ganaja Junction" || got[0].Area != "Lokoja" || got[0].State != "Kogi" || got[0].Kind != "Junction" {
		t.Fatalf("first = %+v, want enriched Ganaja Junction in Kogi", got[0])
	}
	if got[1].Name != "Ganajayi" {
		t.Fatalf("second = %+v", got[1])
	}
	if osm.adminCalls != 1 {
		t.Fatalf("admin calls = %d, want 1", osm.adminCalls)
	}
}

func TestSearchDeduplicatesOSMPlaceAlreadyReturnedByName(t *testing.T) {
	g := &fakeGeocoder{
		reverse:  Place{State: "Kogi"},
		scoped:   []Place{{Name: "Lokoja", State: "Kogi", Kind: "Town", Lat: 7.7787, Lng: 6.729}},
		national: []Place{{Name: "Lokoja", State: "Kogi", Kind: "Town", Lat: 7.7787, Lng: 6.729}},
	}
	osm := &fakeOSM{
		places: []Place{{Name: "lokoja", Kind: "Town", Lat: 7.80, Lng: 6.74}},
		area:   "Lokoja", state: "Kogi",
	}
	got, err := NewService(g, osm).Search(context.Background(), "lokoja", ptr(7.82), ptr(6.61))
	if err != nil {
		t.Fatal(err)
	}
	if len(got) != 1 || got[0].Lat != 7.7787 {
		t.Fatalf("got %+v, want only the Pelias Lokoja", got)
	}
}

func TestSearchReturnsUnavailableWhenEverythingFails(t *testing.T) {
	boom := errors.New("upstream down")
	g := &fakeGeocoder{searchErr: boom}
	if _, err := NewService(g, nil).Search(context.Background(), "zariagi", ptr(7.8), ptr(6.6)); !errors.Is(err, ErrUnavailable) {
		t.Fatalf("err = %v, want ErrUnavailable", err)
	}
	if _, err := NewService(g, &fakeOSM{places: nil}).Search(context.Background(), "zariagi", ptr(7.8), ptr(6.6)); !errors.Is(err, ErrUnavailable) {
		t.Fatalf("err = %v, want ErrUnavailable when OSM also has nothing", err)
	}
	if _, err := NewService(nil, nil).Search(context.Background(), "zariagi", nil, nil); !errors.Is(err, ErrUnavailable) {
		t.Fatalf("err = %v, want ErrUnavailable with no sources", err)
	}
	if _, err := NewService(nil, nil).Reverse(context.Background(), 7.8, 6.6); !errors.Is(err, ErrUnavailable) {
		t.Fatalf("reverse err = %v, want ErrUnavailable with no sources", err)
	}
}

func TestSearchStillAnswersFromOSMWhenPeliasFails(t *testing.T) {
	boom := errors.New("down")
	g := &fakeGeocoder{searchErr: boom, reverseErr: boom}
	osm := &fakeOSM{
		places: []Place{{Name: "Zariagi", Kind: "Town", Lat: 7.8123073, Lng: 6.6392983}},
		area:   "Adavi", state: "Kogi",
	}
	got, err := NewService(g, osm).Search(context.Background(), "zariagi", ptr(7.82), ptr(6.61))
	if err != nil {
		t.Fatal(err)
	}
	if len(got) != 1 || got[0].Name != "Zariagi" || got[0].Area != "Adavi" || got[0].State != "Kogi" {
		t.Fatalf("got %+v", got)
	}
}

type hangingGeocoder struct{}

func (hangingGeocoder) Search(ctx context.Context, _ string, _ int, _, _ *float64) ([]Place, error) {
	<-ctx.Done()
	return nil, ctx.Err()
}
func (hangingGeocoder) Reverse(ctx context.Context, _, _ float64) (Place, error) {
	<-ctx.Done()
	return Place{}, ctx.Err()
}

func TestSearchIsBoundedAndFallsBackToOSMWhenGeocoderHangs(t *testing.T) {
	old := searchTimeout
	searchTimeout = 80 * time.Millisecond
	defer func() { searchTimeout = old }()
	osm := &fakeOSM{
		places: []Place{{Name: "Zariagi", Kind: "Town", Lat: 7.8123073, Lng: 6.6392983}},
		area:   "Adavi", state: "Kogi",
	}
	start := time.Now()
	got, err := NewService(hangingGeocoder{}, osm).Search(context.Background(), "zariagi", ptr(7.82), ptr(6.61))
	if err != nil {
		t.Fatal(err)
	}
	if len(got) != 1 || got[0].Name != "Zariagi" {
		t.Fatalf("got %+v", got)
	}
	if elapsed := time.Since(start); elapsed > 2*time.Second {
		t.Fatalf("search took %s, want it bounded by the timeout", elapsed)
	}
}

func TestReverseMapsUpstreamErrorToUnavailable(t *testing.T) {
	g := &fakeGeocoder{reverseErr: errors.New("boom")}
	if _, err := NewService(g, nil).Reverse(context.Background(), 7.8, 6.6); !errors.Is(err, ErrUnavailable) {
		t.Fatalf("err = %v, want ErrUnavailable", err)
	}
}

func TestHandlerReturns503WhenNoPlaceSourceAnswers(t *testing.T) {
	allow := func(h http.Handler) http.Handler { return h }
	mux := http.NewServeMux()
	NewHandler(NewService(nil, nil)).Routes(mux, httpx.Guards{User: allow})

	rec := httptest.NewRecorder()
	mux.ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/v1/places/search?q=zariagi&lat=7.82&lng=6.61", nil))
	if rec.Code != http.StatusServiceUnavailable || !strings.Contains(rec.Body.String(), "geocoder_unavailable") {
		t.Fatalf("status = %d body = %s", rec.Code, rec.Body.String())
	}
	rec = httptest.NewRecorder()
	mux.ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/v1/places/reverse?lat=7.82&lng=6.61", nil))
	if rec.Code != http.StatusServiceUnavailable || !strings.Contains(rec.Body.String(), "geocoder_unavailable") {
		t.Fatalf("reverse status = %d body = %s", rec.Code, rec.Body.String())
	}
}

func TestSearchRanksExactNameThenSettlementsThenLandmarks(t *testing.T) {
	g := &fakeGeocoder{national: []Place{
		{Name: "Jabilamba check point", Kind: "Landmark", State: "Adamawa", Lat: 9.48, Lng: 12.58},
		{Name: "Jabi District", Kind: "Area", State: "FCT", Lat: 9.06462, Lng: 7.42101},
		{Name: "Jabi", Kind: "Town", State: "FCT", Lat: 9.06028, Lng: 7.42368},
		{Name: "Jabi Lake Mall", Kind: "Mall", State: "FCT", Lat: 9.07689, Lng: 7.42572},
	}}
	got, err := NewService(g, nil).Search(context.Background(), "jabi", nil, nil)
	if err != nil {
		t.Fatal(err)
	}
	var names []string
	for _, p := range got {
		names = append(names, p.Name)
	}
	want := "Jabi,Jabi District,Jabi Lake Mall,Jabilamba check point"
	if strings.Join(names, ",") != want {
		t.Fatalf("order = %v, want %s", names, want)
	}
}

func TestHandlerEncodesAnEmptySearchAsAnEmptyArrayNotNull(t *testing.T) {
	allow := func(h http.Handler) http.Handler { return h }
	mux := http.NewServeMux()
	g := &fakeGeocoder{national: []Place{}}
	NewHandler(NewService(g, &fakeOSM{})).Routes(mux, httpx.Guards{User: allow})
	rec := httptest.NewRecorder()
	mux.ServeHTTP(rec, httptest.NewRequest(http.MethodGet, "/v1/places/search?q=Gidan+Kwano+Minna", nil))
	if rec.Code != http.StatusOK {
		t.Fatalf("status = %d body = %s", rec.Code, rec.Body.String())
	}
	body := strings.TrimSpace(rec.Body.String())
	if body != `{"results":[]}` {
		t.Fatalf("body = %s, want an empty array", body)
	}
}
