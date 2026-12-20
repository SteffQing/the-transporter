package trip

import (
	"context"
	"math"
	"strings"
	"testing"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/pricing"
)

// validationService returns a Service with no database: Publish and Search
// reject bad input before they touch the store, which is what these tests check.
func validationService() *Service {
	return NewService(Config{Rates: pricing.Rates{MaxKoboPerKm: 15000}}, nil, nil, nil, openGate{})
}

func validPublish() PublishInput {
	return PublishInput{
		DepartureAt:      time.Now().Add(2 * time.Hour),
		Seats:            2,
		ContributionKobo: 100000,
		Stops: []PublishStop{
			{Name: "Jabi Park", Area: "Jabi", City: "Abuja", Lat: 9.0765, Lng: 7.3986, MinutesAfterStart: 0},
			{Name: "Lokoja Main Market", Area: "Old Market", City: "Lokoja", Lat: 7.8023, Lng: 6.7429, MinutesAfterStart: 120},
		},
	}
}

func wantBadRequest(t *testing.T, err error, why string) {
	t.Helper()
	if err == nil || httpStatus(err) != 400 {
		t.Fatalf("%s: got %v, want a 400", why, err)
	}
}

func TestPublishValidatesStops(t *testing.T) {
	ctx := context.Background()
	s := validationService()

	cases := map[string]func(*PublishInput){
		"missing stop name":     func(in *PublishInput) { in.Stops[1].Name = "  " },
		"missing stop city":     func(in *PublishInput) { in.Stops[0].City = "" },
		"latitude out of range": func(in *PublishInput) { in.Stops[0].Lat = 91 },
		"longitude out of range": func(in *PublishInput) {
			in.Stops[1].Lng = -181
		},
		"duplicate coordinates": func(in *PublishInput) { in.Stops[1].Lat, in.Stops[1].Lng = in.Stops[0].Lat, in.Stops[0].Lng },
		"first stop offset not zero": func(in *PublishInput) {
			in.Stops[0].MinutesAfterStart = 5
		},
		"stops out of order": func(in *PublishInput) { in.Stops[1].MinutesAfterStart = 0; in.Stops[0].MinutesAfterStart = 0 },
		"one stop":           func(in *PublishInput) { in.Stops = in.Stops[:1] },
		"too early":          func(in *PublishInput) { in.DepartureAt = time.Now().Add(5 * time.Minute) },
		"too far ahead":      func(in *PublishInput) { in.DepartureAt = time.Now().Add(60 * 24 * time.Hour) },
		"too many seats":     func(in *PublishInput) { in.Seats = 9 },
		"notes too long":     func(in *PublishInput) { in.Notes = strings.Repeat("a", 301) },
		"zero contribution":  func(in *PublishInput) { in.ContributionKobo = 0 },
		"above the cost cap": func(in *PublishInput) { in.ContributionKobo = math.MaxInt64 },
		"unknown approval":   func(in *PublishInput) { in.Approval = "sometimes" },
	}
	for name, mutate := range cases {
		in := validPublish()
		mutate(&in)
		_, err := s.Publish(ctx, "driver-1", in)
		wantBadRequest(t, err, name)
	}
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
