package trip

import (
	"context"
	"errors"
	"math"
	"net/http"
	"strings"
	"testing"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/pricing"
	"github.com/steffqing/the-transporter/backend/internal/routing"
)

// stubRouter answers every route request with a straight line between the two
// points and a fixed distance and drive time.
type stubRouter struct {
	distanceM int
	durationS int
	err       error
}

func (r stubRouter) Route(_ context.Context, fromLat, fromLng, toLat, toLng float64) (routing.Route, error) {
	if r.err != nil {
		return routing.Route{}, r.err
	}
	return routing.Route{
		DistanceM: r.distanceM, DurationS: r.durationS,
		Geometry: []routing.Point{{Lat: fromLat, Lng: fromLng}, {Lat: toLat, Lng: toLng}},
	}, nil
}

type stubAlternativeRouter struct{ routes []routing.Route }

func (r stubAlternativeRouter) Route(_ context.Context, _, _, _, _ float64) (routing.Route, error) {
	return r.routes[0], nil
}

func (r stubAlternativeRouter) Routes(_ context.Context, _, _, _, _ float64) ([]routing.Route, error) {
	return r.routes, nil
}

func TestPlanRouteStoresTheSelectedAlternative(t *testing.T) {
	routes := []routing.Route{
		{DistanceM: 180000, DurationS: 8500, Geometry: []routing.Point{{Lat: 9.0, Lng: 7.0}, {Lat: 8.0, Lng: 6.0}}},
		{DistanceM: 191000, DurationS: 9000, Geometry: []routing.Point{{Lat: 9.0, Lng: 7.0}, {Lat: 8.4, Lng: 6.7}, {Lat: 8.0, Lng: 6.0}}},
	}
	s := &Service{router: stubAlternativeRouter{routes: routes}}
	points := []LatLng{{Lat: 9.0, Lng: 7.0}, {Lat: 8.0, Lng: 6.0}}
	selected, minutes, err := s.planRoute(context.Background(), points, 0, routing.RouteID(routes[1]))
	if err != nil {
		t.Fatal(err)
	}
	if int(math.Round(selected.total)) != 191000 || minutes != 150 {
		t.Fatalf("selected distance=%v duration=%d; want 191000m and 150m", selected.total, minutes)
	}
	if len(selected.pts) != 3 || selected.pts[1] != (LatLng{Lat: 8.4, Lng: 6.7}) {
		t.Fatalf("stored geometry is not the selected alternative: %+v", selected.pts)
	}

	if _, _, err := s.planRoute(context.Background(), points, 0, "not-a-route"); httpStatus(err) != http.StatusBadRequest {
		t.Fatalf("stale route ID error = %v, want 400", err)
	}
}

// validationService returns a Service with no database: Publish and Search
// reject bad input before they touch the store, which is what these tests check.
func validationService() *Service {
	return NewService(Config{Rates: pricing.Rates{MaxKoboPerKm: 15000}}, nil, nil, nil, openGate{},
		stubRouter{distanceM: 10000, durationS: 3600})
}

func validPublish() PublishInput {
	return PublishInput{
		From:             Place{Name: "Jabi Park", Area: "Jabi", City: "Abuja", Lat: 9.0765, Lng: 7.3986},
		To:               Place{Name: "Lokoja Main Market", Area: "Old Market", City: "Lokoja", Lat: 7.8023, Lng: 6.7429},
		DepartureAt:      daytime(),
		Seats:            2,
		ContributionKobo: 100000,
	}
}

func wantBadRequest(t *testing.T, err error, why string) {
	t.Helper()
	if err == nil || httpStatus(err) != 400 {
		t.Fatalf("%s: got %v, want a 400", why, err)
	}
}

func TestPublishValidatesOriginAndDestination(t *testing.T) {
	ctx := context.Background()
	s := validationService()

	cases := map[string]func(*PublishInput){
		"missing origin name":          func(in *PublishInput) { in.From.Name = "  " },
		"missing destination name":     func(in *PublishInput) { in.To.Name = "" },
		"origin latitude out of range": func(in *PublishInput) { in.From.Lat = 91 },
		"destination longitude out of range": func(in *PublishInput) {
			in.To.Lng = -181
		},
		"same origin and destination": func(in *PublishInput) { in.To.Lat, in.To.Lng = in.From.Lat, in.From.Lng },
		"too early":                   func(in *PublishInput) { in.DepartureAt = time.Now().Add(5 * time.Minute) },
		"too far ahead":               func(in *PublishInput) { in.DepartureAt = time.Now().Add(60 * 24 * time.Hour) },
		"too many seats":              func(in *PublishInput) { in.Seats = 9 },
		"notes too long":              func(in *PublishInput) { in.Notes = strings.Repeat("a", 301) },
		"zero contribution":           func(in *PublishInput) { in.ContributionKobo = 0 },
		"above the cost cap":          func(in *PublishInput) { in.ContributionKobo = math.MaxInt64 },
		"unknown approval":            func(in *PublishInput) { in.Approval = "sometimes" },
	}
	for name, mutate := range cases {
		in := validPublish()
		mutate(&in)
		_, err := s.Publish(ctx, "driver-1", in)
		wantBadRequest(t, err, name)
	}
}

func TestPublishNeedsARoute(t *testing.T) {
	ctx := context.Background()
	noRouter := NewService(Config{Rates: pricing.Rates{MaxKoboPerKm: 15000}}, nil, nil, nil, openGate{}, nil)
	if _, err := noRouter.Publish(ctx, "driver-1", validPublish()); err == nil || httpStatus(err) != http.StatusServiceUnavailable {
		t.Fatalf("publish without a router: got %v, want a 503", err)
	}
	down := NewService(Config{Rates: pricing.Rates{MaxKoboPerKm: 15000}}, nil, nil, nil, openGate{}, stubRouter{err: errors.New("down")})
	if _, err := down.Publish(ctx, "driver-1", validPublish()); err == nil || httpStatus(err) != http.StatusServiceUnavailable {
		t.Fatalf("publish while routing is down: got %v, want a 503", err)
	}
	bad := NewService(Config{Rates: pricing.Rates{MaxKoboPerKm: 15000}}, nil, nil, nil, openGate{}, stubRouter{distanceM: 0})
	wantBadRequest(t, func() error { _, err := bad.Publish(ctx, "driver-1", validPublish()); return err }(), "no drivable route")
}

func TestSearchNeedsBothCitiesAndAValidDate(t *testing.T) {
	ctx := context.Background()
	s := validationService()
	_, err := s.Search(ctx, SearchQuery{FromCity: "  ", ToCity: "Lokoja", Date: "2026-12-21"})
	wantBadRequest(t, err, "blank from_city")
	_, err = s.Search(ctx, SearchQuery{FromCity: "Abuja", ToCity: "", Date: "2026-12-21"})
	wantBadRequest(t, err, "blank to_city")
	_, err = s.Search(ctx, SearchQuery{FromCity: "Abuja", ToCity: "Lokoja", Date: "21/12/2026"})
	wantBadRequest(t, err, "bad date")
	_, err = s.Search(ctx, SearchQuery{FromCity: "Abuja", ToCity: "Lokoja", Date: "2026-12-21", SearchRadiusKm: 3})
	wantBadRequest(t, err, "radius below 5 km")
	_, err = s.Search(ctx, SearchQuery{FromCity: "Abuja", ToCity: "Lokoja", Date: "2026-12-21", SearchRadiusKm: 150})
	wantBadRequest(t, err, "radius above 100 km")
}

func TestSearchAcceptsCoordinatePairsInsteadOfCityNames(t *testing.T) {
	ctx := context.Background()
	s := validationService()
	lat, lng := 7.8123, 6.6393
	_, err := s.Search(ctx, SearchQuery{FromLat: &lat, ToCity: "Minna", Date: "2026-12-21"})
	wantBadRequest(t, err, "from_lat without from_lng")
	_, err = s.Search(ctx, SearchQuery{ToLng: &lng, FromCity: "Zariagi", Date: "2026-12-21"})
	wantBadRequest(t, err, "to_lng without to_lat")
	_, err = s.Search(ctx, SearchQuery{FromLat: &lat, FromLng: &lng, Date: "2026-12-21"})
	wantBadRequest(t, err, "no destination at all")
	bad := 91.0
	_, err = s.Search(ctx, SearchQuery{FromLat: &bad, FromLng: &lng, ToCity: "Minna", Date: "2026-12-21"})
	wantBadRequest(t, err, "latitude out of range")
}

func TestNearbyValidatesLocationAndBounds(t *testing.T) {
	s := validationService()
	valid := NearbyQuery{Lat: 7.8, Lng: 6.7}

	cases := map[string]func(*NearbyQuery){
		"latitude out of range":  func(q *NearbyQuery) { q.Lat = 91 },
		"longitude out of range": func(q *NearbyQuery) { q.Lng = 181 },
		"radius below minimum":   func(q *NearbyQuery) { q.RadiusKm = -1 },
		"radius above maximum":   func(q *NearbyQuery) { q.RadiusKm = 101 },
		"days below minimum":     func(q *NearbyQuery) { q.Days = -1 },
		"days above maximum":     func(q *NearbyQuery) { q.Days = 31 },
		"limit below minimum":    func(q *NearbyQuery) { q.Limit = -1 },
		"limit above maximum":    func(q *NearbyQuery) { q.Limit = 51 },
	}
	for name, mutate := range cases {
		q := valid
		mutate(&q)
		_, err := s.Nearby(context.Background(), "passenger-1", q)
		wantBadRequest(t, err, name)
	}
}

func TestHaversineM(t *testing.T) {
	// Lokoja Main Market to Ganaja Junction, straight line.
	got := haversineM(7.8023, 6.7429, 7.7820, 6.7230)
	if got < 2500 || got > 3500 {
		t.Fatalf("haversine = %.0f m, want about 3 km", got)
	}
	if d := haversineM(7.8, 6.7, 7.8, 6.7); d != 0 {
		t.Fatalf("same point distance = %v, want 0", d)
	}
}

// daytime is tomorrow at 9 AM in Lagos: always a time a trip may leave.
func daytime() time.Time {
	d := time.Now().In(lagos).AddDate(0, 0, 1)
	return time.Date(d.Year(), d.Month(), d.Day(), 9, 0, 0, 0, lagos)
}

func TestTripsLeaveBetween6AMAnd6PM(t *testing.T) {
	at := func(h, m int) time.Time {
		d := daytime()
		return time.Date(d.Year(), d.Month(), d.Day(), h, m, 0, 0, lagos)
	}
	for _, c := range []struct {
		h, m int
		ok   bool
	}{{5, 59, false}, {6, 0, true}, {12, 30, true}, {17, 59, true}, {18, 0, true}, {18, 1, false}, {23, 0, false}, {0, 0, false}} {
		if got := inDepartureHours(at(c.h, c.m)); got != c.ok {
			t.Errorf("%02d:%02d allowed = %v, want %v", c.h, c.m, got, c.ok)
		}
	}
	// The same 6 AM written in UTC is still 6 AM in Lagos.
	if !inDepartureHours(at(6, 0).UTC()) {
		t.Error("6 AM Lagos given in UTC should be allowed")
	}
	// Arrive by 8 PM: 6 PM with a 2 hour drive is fine, a minute more is not.
	if arrivesInTime(at(18, 0), 120) != nil {
		t.Error("6 PM with a 2 hour drive arrives at 8 PM and should be allowed")
	}
	if err := arrivesInTime(at(18, 0), 121); httpStatus(err) != http.StatusBadRequest || !strings.Contains(err.Error(), "night trips aren't supported; for this drive leave by 5:59 PM") {
		t.Errorf("6 PM with a 2h 1m drive: %v", err)
	}
	if err := arrivesInTime(at(15, 0), 6*60); err == nil || !strings.Contains(err.Error(), "leave by 2:00 PM") {
		t.Errorf("3 PM with a 6 hour drive: %v", err)
	}
	if arrivesInTime(at(7, 0), 13*60) != nil {
		t.Error("7 AM with a 13 hour drive arrives at 8 PM")
	}
	if err := arrivesInTime(at(6, 0), 15*60); err == nil || !strings.Contains(err.Error(), "too long to finish by 8 PM") {
		t.Errorf("a 15 hour drive: %v", err)
	}
}

func TestPublishKeepsToDaylightHours(t *testing.T) {
	ctx := context.Background()
	d := daytime()
	at := func(h int) time.Time { return time.Date(d.Year(), d.Month(), d.Day(), h, 0, 0, 0, lagos) }

	in := validPublish()
	in.DepartureAt = at(21)
	_, err := validationService().Publish(ctx, "driver-1", in)
	wantBadRequest(t, err, "a 9 PM departure")

	// 6 PM with a 3 hour drive would arrive after 8 PM.
	in.DepartureAt = at(18)
	long := NewService(Config{Rates: pricing.Rates{MaxKoboPerKm: 15000}}, nil, nil, nil, openGate{},
		stubRouter{distanceM: 10000, durationS: 3 * 3600})
	_, err = long.Publish(ctx, "driver-1", in)
	wantBadRequest(t, err, "6 PM with a 3 hour drive")
}
