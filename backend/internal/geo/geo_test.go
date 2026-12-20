package geo

import (
	"context"
	"net/http"
	"net/http/httptest"
	"strings"
	"sync"
	"testing"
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
	svc := NewService(g)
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
	got, err := NewService(g).Search(context.Background(), "abuja", nil, nil)
	if err != nil || len(got) != 1 {
		t.Fatalf("got %v, %v", got, err)
	}
	if len(g.calls) != 1 || g.calls[0] != "national" || g.reverses != 0 {
		t.Fatalf("calls = %v reverses = %d, want one nationwide lookup and no reverse", g.calls, g.reverses)
	}
}

func TestSearchShortQueryDoesNothing(t *testing.T) {
	g := &fakeGeocoder{}
	got, err := NewService(g).Search(context.Background(), " l ", ptr(7.8), ptr(6.7))
	if err != nil || len(got) != 0 || len(g.calls) != 0 {
		t.Fatalf("got %v, %v, calls %v", got, err, g.calls)
	}
}

func TestSearchSurvivesFailedReverse(t *testing.T) {
	g := &fakeGeocoder{reverseErr: context.DeadlineExceeded, national: []Place{{Name: "Lokoja", State: "Kogi"}}}
	got, err := NewService(g).Search(context.Background(), "lok", ptr(7.8), ptr(6.74))
	if err != nil || len(got) != 1 {
		t.Fatalf("got %v, %v", got, err)
	}
}

func TestStateLookupIsCached(t *testing.T) {
	g := &fakeGeocoder{reverse: Place{State: "Kogi"}, national: []Place{{Name: "Lokoja"}}}
	svc := NewService(g)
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
	got, err := NewService(g).Reverse(context.Background(), 7.8, 6.74)
	if err != nil {
		t.Fatal(err)
	}
	if got.Name != "Lokoja" || got.State != "Kogi" {
		t.Fatalf("reverse = %+v", got)
	}
}
