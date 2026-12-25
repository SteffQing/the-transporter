package trip

import (
	"context"
	"fmt"
	"log/slog"
	"math"
	"net/http"
	"sort"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/activity"
	"github.com/steffqing/the-transporter/backend/internal/money"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/listing"
	"github.com/steffqing/the-transporter/backend/internal/pricing"
	"github.com/steffqing/the-transporter/backend/internal/routing"
	"github.com/steffqing/the-transporter/backend/internal/rules"
)

// Notifier pushes realtime events to a user's apps (the realtime hub).
type Notifier interface {
	Send(userID, eventType string, data any)
}

// Gatekeeper answers "is this person allowed to do this yet?" (verification + consent).
type Gatekeeper interface {
	CanBook(ctx context.Context, userID string) error    // nil, or an httpx error saying what's missing
	CanPublish(ctx context.Context, userID string) error // same, for drivers
	VehicleSeats(ctx context.Context, driverID string) (int, error)
}

// Router plans the driving route between two coordinates. The routing
// service satisfies it; nil when no routing provider is configured.
type Router interface {
	Route(ctx context.Context, fromLat, fromLng, toLat, toLng float64) (routing.Route, error)
}

type Config struct {
	PayWindow time.Duration
	// Rates holds the price guardrail, and the commission and refund rules for a
	// booking that has no saved version (see ratesFor).
	Rates pricing.Rates
	// ShareURL is the page a shared trip link opens; the token goes after "#".
	ShareURL string
}

type Service struct {
	cfg    Config
	pool   *pgxpool.Pool
	store  *store
	money  *money.Service
	notify Notifier
	gate   Gatekeeper
	router Router
	track  *tracker
	rules  *rules.Cache
}

func NewService(cfg Config, pool *pgxpool.Pool, m *money.Service, n Notifier, g Gatekeeper, r Router) *Service {
	s := &Service{cfg: cfg, pool: pool, store: &store{pool}, money: m, notify: n, gate: g, router: r, rules: rules.NewCache()}
	s.track = newTracker(s)
	return s
}

var lagos = mustLoad("Africa/Lagos")

func mustLoad(name string) *time.Location {
	loc, err := time.LoadLocation(name)
	if err != nil {
		return time.FixedZone("WAT", 3600) // Nigeria has no daylight saving
	}
	return loc
}

// ---------- publishing ----------

// Place is where a trip starts or ends: what the driver picked on the map
// with its coordinates.
type Place struct {
	Name string  `json:"name"`
	Area string  `json:"area"`
	City string  `json:"city"`
	Lat  float64 `json:"lat"`
	Lng  float64 `json:"lng"`
}

// PublishInput is what a driver posts: where they are going from and to, when,
// how many seats and the contribution per seat for the whole route. Drivers
// don't list stops; the driving route between origin and destination is
// planned for them, and passengers board and get off along it.
type PublishInput struct {
	From             Place     `json:"from"`
	To               Place     `json:"to"`
	DepartureAt      time.Time `json:"departure_at"`
	Seats            int       `json:"seats"`
	ContributionKobo int64     `json:"contribution_kobo"`
	Notes            string    `json:"notes"`
	Approval         string    `json:"approval"`
	RouteIndex       int       `json:"route_index"`
	RouteID          string    `json:"route_id"`
}

// routingUnavailable is the 503 drivers and searchers get when the router
// can't plan a route right now.
func routingUnavailable() error {
	return &httpx.Error{
		Status:  http.StatusServiceUnavailable,
		Code:    "routing_unavailable",
		Message: "Route planning is having trouble right now. Try again.",
	}
}

func cleanPlace(p Place, which string) (Place, error) {
	p.Name, p.Area, p.City = strings.TrimSpace(p.Name), strings.TrimSpace(p.Area), strings.TrimSpace(p.City)
	if p.Name == "" {
		return Place{}, httpx.BadRequest("name the " + which)
	}
	if len([]rune(p.Name)) > 120 || len([]rune(p.Area)) > 120 || len([]rune(p.City)) > 120 {
		return Place{}, httpx.BadRequest("place names can be at most 120 characters")
	}
	if outOfRange(p.Lat, p.Lng) {
		return Place{}, httpx.BadRequest("the " + which + " needs a valid lat and lng")
	}
	return p, nil
}

// routeProviderChanged is the 409 for a route whose provider can't plan it
// now. The driver must pick again and see the other provider's routes.
func routeProviderChanged() error {
	return &httpx.Error{
		Status:  http.StatusConflict,
		Code:    "route_provider_changed",
		Message: "The map service changed. Pick your route again.",
	}
}

// routesWith plans the alternatives between two points with the named
// provider only. A router that can choose between providers is asked for that
// one. A router with a single provider is used only when it is that provider.
// If the provider can't do it, the answer is the 409 above: never a quiet swap
// to another provider, which would plan a different corridor.
func (s *Service) routesWith(ctx context.Context, provider string, a, b LatLng) ([]routing.Route, error) {
	if pr, ok := s.router.(routing.ProviderRouter); ok {
		options, err := pr.RoutesWith(ctx, provider, a.Lat, a.Lng, b.Lat, b.Lng)
		if err != nil {
			slog.Warn("trip route planning failed", "provider", provider, "err", err)
			return nil, routeProviderChanged()
		}
		return options, nil
	}
	if routing.ProviderName(s.router) != provider {
		return nil, routeProviderChanged()
	}
	if alternatives, ok := s.router.(routing.AlternativeRouter); ok {
		options, err := alternatives.Routes(ctx, a.Lat, a.Lng, b.Lat, b.Lng)
		if err != nil {
			slog.Warn("trip route planning failed", "err", err)
			return nil, routingUnavailable()
		}
		return options, nil
	}
	r, err := s.router.Route(ctx, a.Lat, a.Lng, b.Lat, b.Lng)
	if err != nil {
		slog.Warn("trip route planning failed", "err", err)
		return nil, routingUnavailable()
	}
	return []routing.Route{r}, nil
}

// planRoute asks the router for the driving route through points, one leg
// between each consecutive pair, and returns the stitched route and the total
// drive time in minutes.
func (s *Service) planRoute(ctx context.Context, points []LatLng, routeIndex int, routeID string) (*tripRoute, int, error) {
	if s.router == nil {
		return nil, 0, routingUnavailable()
	}
	provider, hash := routing.SplitRouteID(routeID)
	legs := make([]routeLeg, 0, len(points)-1)
	seconds := 0
	for i := 0; i+1 < len(points); i++ {
		var r routing.Route
		if provider != "" {
			// The route was planned by a named provider: replan with that same one,
			// whatever is preferred now, so the driver keeps the corridor they saw.
			options, err := s.routesWith(ctx, provider, points[i], points[i+1])
			if err != nil {
				return nil, 0, err
			}
			found := false
			for _, option := range options {
				if routing.RouteID(option) == hash {
					r, found = option, true
					break
				}
			}
			if !found {
				return nil, 0, httpx.BadRequest("the selected driving route has changed; choose a route again")
			}
		} else if alternatives, ok := s.router.(routing.AlternativeRouter); ok {
			options, err := alternatives.Routes(ctx, points[i].Lat, points[i].Lng, points[i+1].Lat, points[i+1].Lng)
			if err != nil {
				slog.Warn("trip route planning failed", "err", err)
				return nil, 0, routingUnavailable()
			}
			if routeID != "" {
				found := false
				for _, option := range options {
					if routing.RouteID(option) == routeID {
						r, found = option, true
						break
					}
				}
				if !found {
					return nil, 0, httpx.BadRequest("the selected driving route has changed; choose a route again")
				}
			} else {
				if routeIndex < 0 || routeIndex >= len(options) {
					return nil, 0, httpx.BadRequest("the selected driving route is no longer available; choose a route again")
				}
				r = options[routeIndex]
			}
		} else {
			if routeIndex != 0 {
				return nil, 0, httpx.BadRequest("the selected alternative route is not available")
			}
			var err error
			r, err = s.router.Route(ctx, points[i].Lat, points[i].Lng, points[i+1].Lat, points[i+1].Lng)
			if err != nil {
				slog.Warn("trip route planning failed", "err", err)
				return nil, 0, routingUnavailable()
			}
			if routeID != "" && routing.RouteID(r) != routeID {
				return nil, 0, httpx.BadRequest("the selected driving route has changed; choose a route again")
			}
		}
		leg := routeLeg{distanceM: r.DistanceM}
		for _, p := range r.Geometry {
			leg.pts = append(leg.pts, LatLng{Lat: p.Lat, Lng: p.Lng})
		}
		legs = append(legs, leg)
		seconds += r.DurationS
	}
	route, err := newTripRoute(legs)
	if err != nil {
		return nil, 0, httpx.BadRequest("we couldn't find a driving route between those places")
	}
	minutes := int(math.Round(float64(seconds) / 60))
	if minutes < 1 {
		minutes = 1
	}
	return route, minutes, nil
}

// Publish creates a trip the driver is already planning to make. The driving
// route between origin and destination is planned now and stored with the
// trip; the origin and destination become the trip's two stops (the timetable
// anchors), with arrival at the drive time the router reports.
func (s *Service) Publish(ctx context.Context, driverID string, in PublishInput) (Trip, error) {
	if err := s.gate.CanPublish(ctx, driverID); err != nil {
		return Trip{}, err
	}
	approval := strings.ToLower(strings.TrimSpace(in.Approval))
	if approval == "" {
		approval = ApprovalManual
	}
	now := time.Now()
	switch {
	case in.DepartureAt.Before(now.Add(30 * time.Minute)):
		return Trip{}, httpx.BadRequest("departure must be at least 30 minutes from now")
	case in.DepartureAt.After(now.Add(30 * 24 * time.Hour)):
		return Trip{}, httpx.BadRequest("you can publish trips up to 30 days ahead")
	case len(in.Notes) > 300:
		return Trip{}, httpx.BadRequest("notes can be at most 300 characters")
	case !inDepartureHours(in.DepartureAt):
		return Trip{}, httpx.BadRequest(departureHoursMessage)
	case approval != ApprovalManual && approval != ApprovalAuto:
		return Trip{}, httpx.BadRequest("approval must be manual or auto")
	case in.ContributionKobo <= 0:
		return Trip{}, httpx.BadRequest("contribution per seat must be above zero")
	}
	from, err := cleanPlace(in.From, "origin")
	if err != nil {
		return Trip{}, err
	}
	to, err := cleanPlace(in.To, "destination")
	if err != nil {
		return Trip{}, err
	}
	if from.Lat == to.Lat && from.Lng == to.Lng {
		return Trip{}, httpx.BadRequest("the origin and destination can't be the same place")
	}
	maxSeats, err := s.gate.VehicleSeats(ctx, driverID)
	if err != nil {
		return Trip{}, err
	}
	if in.Seats < 1 || in.Seats > maxSeats {
		return Trip{}, httpx.BadRequest("seats must be between 1 and your vehicle's passenger seats")
	}
	route, minutes, err := s.planRoute(ctx, []LatLng{{from.Lat, from.Lng}, {to.Lat, to.Lng}}, in.RouteIndex, in.RouteID)
	if err != nil {
		return Trip{}, err
	}
	if err := arrivesInTime(in.DepartureAt, minutes); err != nil {
		return Trip{}, err
	}
	total := int(math.Round(route.total))
	if max := s.cfg.Rates.MaxContribution(total); in.ContributionKobo > max {
		return Trip{}, httpx.BadRequest("contribution per seat must be above zero and at most the cost-sharing limit for this distance")
	}

	t := Trip{
		DriverID: driverID, Approval: approval, DepartureAt: in.DepartureAt, SeatsTotal: in.Seats,
		ContributionKobo: in.ContributionKobo, TotalDistanceM: total, Notes: strings.TrimSpace(in.Notes), route: route,
	}
	t.Stops = []Stop{
		{Seq: 0, Name: from.Name, Area: from.Area, City: from.City, Lat: from.Lat, Lng: from.Lng,
			MinutesAfterStart: 0, At: t.DepartureAt, DistanceFromStart: 0},
		{Seq: 1, Name: to.Name, Area: to.Area, City: to.City, Lat: to.Lat, Lng: to.Lng,
			MinutesAfterStart: minutes, At: t.DepartureAt.Add(time.Duration(minutes) * time.Minute), DistanceFromStart: total},
	}

	err = db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		var err error
		t.ID, err = s.store.insertTrip(ctx, tx, t)
		return err
	})
	if err != nil {
		return Trip{}, err
	}
	return s.store.getTrip(ctx, s.pool, t.ID, false)
}

// ensureRoute plans and saves the driving route for a trip published before
// routes were stored (trips published now already have theirs). It fills in
// t.route and the route distances of its stops. Called best-effort from
// search and booking so old trips keep working.
func (s *Service) ensureRoute(ctx context.Context, t *Trip) error {
	if t.route != nil || s.router == nil || len(t.Stops) < 2 {
		return nil
	}
	points := make([]LatLng, len(t.Stops))
	for i, st := range t.Stops {
		points[i] = LatLng{Lat: st.Lat, Lng: st.Lng}
	}
	route, _, err := s.planRoute(ctx, points, 0, "")
	if err != nil {
		return err
	}
	total := int(math.Round(route.total))
	distances := stopDistances(route, t.Stops)
	geo, err := route.geoJSON()
	if err != nil {
		return err
	}
	if err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		return s.store.saveRoute(ctx, tx, t.ID, geo, total, distances)
	}); err != nil {
		return err
	}
	t.route = route
	t.TotalDistanceM = total
	for i := range t.Stops {
		t.Stops[i].DistanceFromStart = distances[i]
	}
	return nil
}

func outOfRange(lat, lng float64) bool {
	return lat < -90 || lat > 90 || lng < -180 || lng > 180
}

// haversineM is the great-circle distance in metres.
func haversineM(lat1, lng1, lat2, lng2 float64) float64 {
	const earthR = 6_371_000.0
	rad := math.Pi / 180
	dLat := (lat2 - lat1) * rad
	dLng := (lng2 - lng1) * rad
	h := math.Sin(dLat/2)*math.Sin(dLat/2) +
		math.Cos(lat1*rad)*math.Cos(lat2*rad)*math.Sin(dLng/2)*math.Sin(dLng/2)
	return 2 * earthR * math.Asin(math.Sqrt(h))
}

// ---------- searching ----------

// stopMatchRadiusM is how close a picked destination must be to the driver's
// route to count as being served by it, and how close a picked origin must be
// to a stop on trips without a stored route.
const stopMatchRadiusM = 25000

type SearchQuery struct {
	FromCity       string `json:"from_city"` // the picked place's name; also matched against stop cities when no coordinates are given
	ToCity         string `json:"to_city"`
	Date           string `json:"date"` // YYYY-MM-DD, Lagos time
	Seats          int    `json:"seats"`
	SearchRadiusKm int    `json:"search_radius_km"` // how far off the route the pickup may be
	// Optional coordinates of the places the passenger picked. When set, the
	// trip's driving route is matched: the pickup and drop-off are anywhere
	// along it, in order, and the result boards/alights at those points.
	FromLat, FromLng *float64 `json:"-"`
	ToLat, ToLng     *float64 `json:"-"`
	// Who is searching. Their own trips are left out: a driver can ride, but
	// not on a trip they drive.
	PassengerID string `json:"-"`
}

// Result is one trip card in search results.
type Result struct {
	TripID   string     `json:"trip_id"`
	Approval string     `json:"approval"` // "manual" or "auto"
	Board    Stop       `json:"board"`    // boarding point along the route
	Alight   Stop       `json:"alight"`   // alighting point along the route
	Driver   DriverCard `json:"driver"`
	// SeatsLeft is free on the stretch between Board and Alight; PriceKobo is
	// per seat for that stretch.
	SeatsLeft int   `json:"seats_left"`
	PriceKobo int64 `json:"price_kobo"`
}

// searchMatch is a trip that serves the searched-for stretch, with the points
// along its route where the passenger boards and gets off.
type searchMatch struct {
	board, alight Stop
}

func (s *Service) Search(ctx context.Context, q SearchQuery) ([]Result, error) {
	q.FromCity, q.ToCity = strings.TrimSpace(q.FromCity), strings.TrimSpace(q.ToCity)
	if (q.FromLat == nil) != (q.FromLng == nil) {
		return nil, httpx.BadRequest("from_lat and from_lng must be given together")
	}
	if (q.ToLat == nil) != (q.ToLng == nil) {
		return nil, httpx.BadRequest("to_lat and to_lng must be given together")
	}
	if (q.FromCity == "" && q.FromLat == nil) || (q.ToCity == "" && q.ToLat == nil) {
		return nil, httpx.BadRequest("choose where you're leaving from and where you're going")
	}
	if q.FromLat != nil && outOfRange(*q.FromLat, *q.FromLng) || q.ToLat != nil && outOfRange(*q.ToLat, *q.ToLng) {
		return nil, httpx.BadRequest("coordinates are out of range")
	}
	day, err := time.ParseInLocation("2006-01-02", q.Date, lagos)
	if err != nil {
		return nil, httpx.BadRequest("date must look like 2026-11-20")
	}
	if q.Seats < 1 {
		q.Seats = 1
	}
	if q.SearchRadiusKm == 0 {
		q.SearchRadiusKm = 10 // the app widens it in 5 km steps, up to 30
	}
	if q.SearchRadiusKm < 5 || q.SearchRadiusKm > 30 {
		return nil, httpx.BadRequest("search_radius_km must be between 5 and 30")
	}
	trips, err := s.store.searchCandidates(ctx, day, day.Add(24*time.Hour))
	if err != nil {
		return nil, err
	}
	now := time.Now()
	out := make([]Result, 0, len(trips))
	heldBy, cards, err := s.store.seatsAndCards(ctx, trips)
	if err != nil {
		return nil, err
	}
	for i := range trips {
		t := &trips[i]
		if t.DriverID == q.PassengerID {
			continue
		}
		if err := s.ensureRoute(ctx, t); err != nil {
			slog.Warn("search: could not plan legacy trip route", "trip", t.ID, "err", err)
		}
		m, ok := matchTrip(t, q, now)
		if !ok {
			continue
		}
		holds := heldBy[t.ID]
		card, ok := cards[t.DriverID]
		if !ok {
			if card, err = s.store.driverCard(ctx, t.DriverID); err != nil {
				return nil, err
			}
			cards[t.DriverID] = card
		}
		boardM, alightM := m.board.DistanceFromStart, m.alight.DistanceFromStart
		out = append(out, Result{
			TripID: t.ID, Approval: t.Approval, Board: m.board, Alight: m.alight, Driver: card,
			SeatsLeft: seatsFree(t.SeatsTotal, holds, boardM, alightM),
			PriceKobo: pricing.SegmentFare(t.ContributionKobo, alightM-boardM, t.TotalDistanceM, 1),
		})
	}
	sort.Slice(out, func(i, j int) bool { return out[i].Board.At.Before(out[j].Board.At) })
	s.recordSearch(ctx, q, len(out))
	return out, nil
}

// NearbyQuery describes the passenger's current location and discovery window.
// It has no destination: this feed discovers journeys whose planned road passes
// nearby; route-segment compatibility is checked when a destination is chosen.
type NearbyQuery struct {
	Lat, Lng float64
	RadiusKm int
	Days     int
	Limit    int
}

// NearbyResult is a discoverable journey, not a proposed pickup booking.
// Pickup optimisation happens only after the passenger selects a driver.
type NearbyResult struct {
	TripID            string     "json:\"trip_id\""
	Approval          string     "json:\"approval\""
	From              Place      "json:\"from\""
	To                Place      "json:\"to\""
	DepartureAt       time.Time  "json:\"departure_at\""
	ArrivalAt         time.Time  "json:\"arrival_at\""
	DistanceFromUserM int        "json:\"distance_from_user_m\""
	SeatsLeft         int        "json:\"seats_left\""
	ContributionKobo  int64      "json:\"contribution_kobo\""
	Driver            DriverCard "json:\"driver\""
}

// Nearby returns upcoming published journeys whose actual driving route passes
// within the requested radius. It never treats the driver's origin as a proxy
// for route proximity and never creates a pickup stop.
func (s *Service) Nearby(ctx context.Context, passengerID string, q NearbyQuery) ([]NearbyResult, error) {
	if outOfRange(q.Lat, q.Lng) {
		return nil, httpx.BadRequest("coordinates are out of range")
	}
	if q.RadiusKm == 0 {
		q.RadiusKm = 25
	}
	if q.RadiusKm < 1 || q.RadiusKm > 100 {
		return nil, httpx.BadRequest("radius_km must be between 1 and 100")
	}
	if q.Days == 0 {
		q.Days = 7
	}
	if q.Days < 1 || q.Days > 30 {
		return nil, httpx.BadRequest("days must be between 1 and 30")
	}
	if q.Limit == 0 {
		q.Limit = 20
	}
	if q.Limit < 1 || q.Limit > 50 {
		return nil, httpx.BadRequest("limit must be between 1 and 50")
	}

	now := time.Now()
	trips, err := s.store.nearbyCandidates(ctx, passengerID, now, now.Add(time.Duration(q.Days)*24*time.Hour),
		q.Lat, q.Lng, float64(q.RadiusKm)*1000, q.Limit*10)
	if err != nil {
		return nil, err
	}

	out := make([]NearbyResult, 0, q.Limit)
	heldBy, cards, err := s.store.seatsAndCards(ctx, trips)
	if err != nil {
		return nil, err
	}
	for i := range trips {
		t := &trips[i]
		if t.route == nil {
			if err := s.ensureRoute(ctx, t); err != nil {
				slog.Warn("nearby: could not plan legacy trip route", "trip", t.ID, "err", err)
				continue
			}
		}
		if t.route == nil || len(t.Stops) < 2 {
			continue
		}
		_, off := t.route.project(q.Lat, q.Lng)
		if off > float64(q.RadiusKm)*1000 {
			continue
		}
		holds := heldBy[t.ID]
		seatsLeft := seatsFree(t.SeatsTotal, holds, 0, t.TotalDistanceM)
		if seatsLeft == 0 {
			continue
		}
		card, ok := cards[t.DriverID]
		if !ok {
			if card, err = s.store.driverCard(ctx, t.DriverID); err != nil {
				return nil, err
			}
			cards[t.DriverID] = card
		}
		from, to := t.Stops[0], t.Stops[len(t.Stops)-1]
		out = append(out, NearbyResult{
			TripID: t.ID, Approval: t.Approval,
			From:        Place{Name: from.Name, Area: from.Area, City: from.City, Lat: from.Lat, Lng: from.Lng},
			To:          Place{Name: to.Name, Area: to.Area, City: to.City, Lat: to.Lat, Lng: to.Lng},
			DepartureAt: t.DepartureAt, ArrivalAt: to.At,
			DistanceFromUserM: int(math.Round(off)),
			SeatsLeft:         seatsLeft, ContributionKobo: t.ContributionKobo, Driver: card,
		})
		if len(out) == q.Limit {
			break
		}
	}
	return out, nil
}

// matchTrip matches a published trip against a search: the trip must pass
// within the pickup radius of the passenger's origin and within
// stopMatchRadiusM of their destination, with the drop-off further along the
// route than the pickup, and the driver must not have passed the pickup yet.
func matchTrip(t *Trip, q SearchQuery, now time.Time) (searchMatch, bool) {
	if t.route == nil {
		// A trip published before routes were stored and routing is
		// unavailable: fall back to matching its stops.
		return matchStops(t, q, now)
	}
	board, ok := matchPoint(t, q.FromLat, q.FromLng, q.FromCity, "Pick-up", float64(q.SearchRadiusKm)*1000)
	if !ok {
		return searchMatch{}, false
	}
	alight, ok := matchPoint(t, q.ToLat, q.ToLng, q.ToCity, "Drop-off", stopMatchRadiusM)
	if !ok {
		return searchMatch{}, false
	}
	if alight.DistanceFromStart <= board.DistanceFromStart || !board.At.After(now) {
		return searchMatch{}, false
	}
	return searchMatch{board: board, alight: alight}, true
}

// matchPoint matches one end of a search: with coordinates, the point on the
// trip's route nearest the picked place, if it is within radiusM of the road;
// with a city name only, the stop in that city.
func matchPoint(t *Trip, lat, lng *float64, city, fallbackName string, radiusM float64) (Stop, bool) {
	if t.route != nil && lat != nil && lng != nil {
		along, off := t.route.project(*lat, *lng)
		if off > radiusM {
			return Stop{}, false
		}
		return routeStop(t, along, city, fallbackName), true
	}
	return stopByCity(t, city)
}

// routeStop is a boarding or alighting point at distance along the trip's
// route. Its name is the picked place it serves ("Zariagi", "Lapai").
func routeStop(t *Trip, along float64, name, fallback string) Stop {
	d := int(math.Round(along))
	if d < 0 {
		d = 0
	}
	if d > t.TotalDistanceM {
		d = t.TotalDistanceM
	}
	name = strings.TrimSpace(name)
	if name == "" {
		name = fallback
	}
	minutes := interpolateMinutes(t.Stops, float64(d))
	at := t.route.pointAt(float64(d))
	return Stop{
		Seq: anchorSeq(t.Stops, float64(d)), Name: name, Lat: at.Lat, Lng: at.Lng,
		MinutesAfterStart: minutes, At: t.DepartureAt.Add(time.Duration(minutes) * time.Minute),
		DistanceFromStart: d,
	}
}

// stopByCity finds the first stop in a city (case-insensitive).
func stopByCity(t *Trip, city string) (Stop, bool) {
	city = strings.TrimSpace(city)
	if city == "" {
		return Stop{}, false
	}
	for _, st := range t.Stops {
		if strings.EqualFold(strings.TrimSpace(st.City), city) {
			return st, true
		}
	}
	return Stop{}, false
}

// matchStops is stop-based matching for trips without a stored route: the
// earliest stop in the searched city, or within the radius of the picked
// coordinates, and any later stop that matches the destination the same way.
func matchStops(t *Trip, q SearchQuery, now time.Time) (searchMatch, bool) {
	hits := func(st Stop, city string, lat, lng *float64, radiusM float64) bool {
		if lat != nil && lng != nil {
			return haversineM(*lat, *lng, st.Lat, st.Lng) <= radiusM
		}
		return strings.TrimSpace(city) != "" && strings.EqualFold(strings.TrimSpace(st.City), strings.TrimSpace(city))
	}
	boardIdx := -1
	for i, st := range t.Stops {
		if hits(st, q.FromCity, q.FromLat, q.FromLng, float64(q.SearchRadiusKm)*1000) {
			boardIdx = i
			break
		}
	}
	if boardIdx < 0 || !t.Stops[boardIdx].At.After(now) {
		return searchMatch{}, false
	}
	for j := boardIdx + 1; j < len(t.Stops); j++ {
		if hits(t.Stops[j], q.ToCity, q.ToLat, q.ToLng, stopMatchRadiusM) {
			return searchMatch{board: t.Stops[boardIdx], alight: t.Stops[j]}, true
		}
	}
	return searchMatch{}, false
}

// ---------- viewing ----------

// Detail is the trip details screen: route, driver, and (when the passenger
// has picked stops) seats and price for their segment.
type Detail struct {
	Trip
	Driver   DriverCard   `json:"driver"`
	Segment  *SegmentInfo `json:"segment,omitempty"`
	Location *Location    `json:"location,omitempty"` // live, only while in progress and only for people on the trip
}

type SegmentInfo struct {
	BoardM    int   `json:"board_m"`
	AlightM   int   `json:"alight_m"`
	SeatsLeft int   `json:"seats_left"`
	PriceKobo int64 `json:"price_kobo"` // per seat
}

func (s *Service) Detail(ctx context.Context, caller httpx.Identity, tripID string, boardM, alightM *int) (Detail, error) {
	t, err := s.store.getTrip(ctx, s.pool, tripID, false)
	if err != nil {
		return Detail{}, err
	}
	d := Detail{Trip: t}
	if d.Driver, err = s.store.driverCard(ctx, t.DriverID); err != nil {
		return d, err
	}
	if boardM != nil && alightM != nil {
		if *boardM < 0 || *alightM > t.TotalDistanceM || *boardM >= *alightM {
			return d, httpx.BadRequest("pick a pickup point before your drop-off point")
		}
		holds, err := s.store.heldSeats(ctx, s.pool, t.ID)
		if err != nil {
			return d, err
		}
		d.Segment = &SegmentInfo{
			BoardM: *boardM, AlightM: *alightM,
			SeatsLeft: seatsFree(t.SeatsTotal, holds, *boardM, *alightM),
			PriceKobo: pricing.SegmentFare(t.ContributionKobo, *alightM-*boardM, t.TotalDistanceM, 1),
		}
	}
	if t.Status == InProgress && s.onTrip(ctx, caller, t) {
		d.Location = s.track.last(t.ID)
	}
	return d, nil
}

func (s *Service) onTrip(ctx context.Context, caller httpx.Identity, t Trip) bool {
	if caller.UserID == t.DriverID || s.isAdmin(ctx, caller.UserID) {
		return true
	}
	bs, err := s.store.tripBookings(ctx, s.pool, t.ID, Confirmed)
	if err != nil {
		return false
	}
	for _, b := range bs {
		if b.PassengerID == caller.UserID {
			return true
		}
	}
	return false
}

// DriverTrip is a row on the driver's "My trips" screen.
type DriverTrip struct {
	Trip
	Pending        int `json:"pending_requests"`
	SeatsConfirmed int `json:"seats_confirmed"`
}

func (s *Service) DriverTrips(ctx context.Context, driverID string) ([]DriverTrip, error) {
	trips, err := s.store.driverTrips(ctx, driverID)
	if err != nil {
		return nil, err
	}
	ids := make([]string, len(trips))
	for i, t := range trips {
		ids[i] = t.ID
	}
	counts, err := s.store.seatCounts(ctx, ids)
	if err != nil {
		return nil, err
	}
	out := make([]DriverTrip, len(trips))
	for i, t := range trips {
		c := counts[t.ID]
		out[i] = DriverTrip{Trip: t, Pending: c.pending, SeatsConfirmed: c.confirmed}
	}
	return out, nil
}

// AdminTrips is one page of trips for the admin site, and where the next starts.
func (s *Service) AdminTrips(ctx context.Context, q listing.Query) ([]AdminTrip, *string, error) {
	return s.store.adminTrips(ctx, q)
}

// ---------- running the trip ----------

func (s *Service) ownTrip(ctx context.Context, q db.DBTX, driverID, tripID string, lock bool) (Trip, error) {
	t, err := s.store.getTrip(ctx, q, tripID, lock)
	if err != nil {
		return t, err
	}
	if t.DriverID != driverID {
		return t, httpx.NotFound("trip not found")
	}
	return t, nil
}

// Start: the driver has set off. Unanswered requests expire and unpaid
// approvals lose their seat; confirmed passengers get live tracking.
func (s *Service) Start(ctx context.Context, driverID, tripID string) (Trip, error) {
	var riders []string
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		t, err := s.ownTrip(ctx, tx, driverID, tripID, true)
		if err != nil {
			return err
		}
		if t.Status != Published {
			return httpx.Conflict("only a published trip can be started")
		}
		if time.Until(t.DepartureAt) > 2*time.Hour {
			return httpx.Conflict("you can start a trip up to 2 hours before departure")
		}
		if err := s.store.setTripStatus(ctx, tx, tripID, []TripStatus{Published}, InProgress, nil); err != nil {
			return err
		}
		bs, err := s.store.tripBookings(ctx, tx, tripID, Pending, Approved, Confirmed)
		if err != nil {
			return err
		}
		for _, b := range bs {
			switch b.Status {
			case Pending:
				_, err = s.store.moveBooking(ctx, tx, b.ID, Pending, bookingChange{to: Expired})
			case Approved:
				_, err = s.store.moveBooking(ctx, tx, b.ID, Approved, bookingChange{to: Released})
			case Confirmed:
				riders = append(riders, b.PassengerID)
			}
			if err != nil {
				return err
			}
		}
		return nil
	})
	if err != nil {
		return Trip{}, err
	}
	s.track.begin(driverID, tripID, riders)
	for _, r := range riders {
		s.notify.Send(r, "trip.started", map[string]string{"trip_id": tripID})
	}
	return s.store.getTrip(ctx, s.pool, tripID, false)
}

// Complete: everyone's been dropped off. Boarded passengers' bookings
// complete and the driver's payout is queued (one transfer for the whole
// trip); confirmed passengers who were never picked up are refunded. All in
// one transaction.
func (s *Service) Complete(ctx context.Context, driverID, tripID string) (Trip, error) {
	var done tripEnd
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		t, err := s.ownTrip(ctx, tx, driverID, tripID, true)
		if err != nil {
			return err
		}
		done, err = s.completeTx(ctx, tx, t)
		return err
	})
	if err != nil {
		return Trip{}, err
	}
	s.afterComplete(done)
	return s.store.getTrip(ctx, s.pool, tripID, false)
}

// tripEnd is who to tell once a trip's ending has committed.
type tripEnd struct {
	tripID, driverID string
	wasInProgress    bool
	completed        []string // passengers whose booking completed (or was settled as a no-show)
	cancelled        []string // passengers whose booking was cancelled
	reason           string
	refunded         int64 // kobo owed back to passengers because of it (cancelTx only)
}

const notPickedUp = "not picked up"

// completeTx ends a trip in progress. Call with the trip row locked.
func (s *Service) completeTx(ctx context.Context, tx pgx.Tx, t Trip) (tripEnd, error) {
	out := tripEnd{tripID: t.ID, driverID: t.DriverID, wasInProgress: true, reason: notPickedUp}
	if err := s.store.setTripStatus(ctx, tx, t.ID, []TripStatus{InProgress}, TripDone, nil); err != nil {
		return out, err
	}
	bs, err := s.store.tripBookings(ctx, tx, t.ID, Confirmed)
	if err != nil {
		return out, err
	}
	var earned []money.Earning // each with the commission of its own booking
	// Passengers who cancelled late left a fee, shared like a fare.
	left, err := s.store.tripBookings(ctx, tx, t.ID, Cancelled)
	if err != nil {
		return out, err
	}
	for _, b := range left {
		if b.CancelFeeKobo > 0 {
			rates, err := s.ratesFor(ctx, tx, b)
			if err != nil {
				return out, err
			}
			earned = append(earned, money.Earning{AmountKobo: b.CancelFeeKobo, CommissionPct: rates.CommissionPct})
		}
	}
	for _, b := range bs {
		if b.BoardedAt == nil && b.NoShowAt != nil {
			// The driver waited at the stop and the passenger wasn't there:
			// part of the fare goes back, the rest is shared like a fare.
			rates, err := s.ratesFor(ctx, tx, b)
			if err != nil {
				return out, err
			}
			refund, fee := rates.NoShowSplit(b.AmountKobo)
			reason := didntShow
			if _, err := s.store.moveBooking(ctx, tx, b.ID, Confirmed, bookingChange{to: NoShow, reason: &reason}); err != nil {
				return out, err
			}
			if err := s.store.setNoShowFee(ctx, tx, b.ID, fee, nil); err != nil {
				return out, err
			}
			if err := s.money.RefundPart(ctx, tx, b.ID, b.PassengerID, "noshow", refund); err != nil {
				return out, err
			}
			if fee > 0 {
				earned = append(earned, money.Earning{AmountKobo: fee, CommissionPct: rates.CommissionPct})
			}
			out.completed = append(out.completed, b.PassengerID)
			continue
		}
		if b.BoardedAt == nil {
			// Paid, never picked up and never reported missing: the passenger gets their money back.
			reason := notPickedUp
			if _, err := s.store.moveBooking(ctx, tx, b.ID, Confirmed, bookingChange{to: Cancelled, reason: &reason}); err != nil {
				return out, err
			}
			if err := s.money.Refund(ctx, tx, b.ID, b.PassengerID); err != nil {
				return out, err
			}
			out.cancelled = append(out.cancelled, b.PassengerID)
			continue
		}
		if _, err := s.store.moveBooking(ctx, tx, b.ID, Confirmed, bookingChange{to: Completed}); err != nil {
			return out, err
		}
		rates, err := s.ratesFor(ctx, tx, b)
		if err != nil {
			return out, err
		}
		earned = append(earned, money.Earning{AmountKobo: b.AmountKobo, CommissionPct: rates.CommissionPct})
		out.completed = append(out.completed, b.PassengerID)
	}
	return out, s.money.Payout(ctx, tx, t.ID, t.DriverID, earned)
}

func (s *Service) afterComplete(e tripEnd) {
	s.track.end(e.driverID, e.tripID)
	for _, p := range e.completed {
		s.notify.Send(p, "trip.completed", map[string]string{"trip_id": e.tripID})
	}
	for _, p := range e.cancelled {
		s.notify.Send(p, "trip.cancelled", map[string]string{"trip_id": e.tripID, "reason": e.reason})
	}
}

// CancelTrip: the driver isn't going. Every paid passenger is refunded in full, to their bank account.
func (s *Service) CancelTrip(ctx context.Context, driverID, tripID, reason string) (Trip, error) {
	if reason == "" {
		reason = "the driver cancelled the trip"
	}
	var off tripEnd
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		t, err := s.ownTrip(ctx, tx, driverID, tripID, true)
		if err != nil {
			return err
		}
		off, err = s.cancelTx(ctx, tx, t, []TripStatus{Published}, &driverID, reason)
		return err
	})
	if err != nil {
		return Trip{}, err
	}
	s.afterCancel(off, false)
	return s.store.getTrip(ctx, s.pool, tripID, false)
}

// AdminCancelTrip lets support call a trip off, even one already on the
// road (a breakdown, a dispute). Every paid passenger is refunded in full
// and the driver is not paid.
func (s *Service) AdminCancelTrip(ctx context.Context, adminID, tripID, reason string) (Trip, error) {
	if reason == "" {
		reason = "cancelled by support"
	}
	var off tripEnd
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		t, err := s.store.getTrip(ctx, tx, tripID, true)
		if err != nil {
			return err
		}
		off, err = s.cancelTx(ctx, tx, t, []TripStatus{Published, InProgress}, &adminID, reason)
		if err != nil {
			return err
		}
		return activity.Log(ctx, tx, activity.Entry{AdminID: adminID, Action: activity.TripCancelled, PersonID: t.DriverID,
			Others: off.cancelled, TripID: t.ID, AmountKobo: off.refunded, Reason: reason})
	})
	if err != nil {
		return Trip{}, err
	}
	s.afterCancel(off, true)
	return s.store.getTrip(ctx, s.pool, tripID, false)
}

// cancelTx calls a trip off and refunds every paid booking. Call with the
// trip row locked. by is who cancelled (nil when the system did).
func (s *Service) cancelTx(ctx context.Context, tx pgx.Tx, t Trip, from []TripStatus, by *string, reason string) (tripEnd, error) {
	out := tripEnd{tripID: t.ID, driverID: t.DriverID, wasInProgress: t.Status == InProgress, reason: reason}
	if err := s.store.setTripStatus(ctx, tx, t.ID, from, TripOff, &reason); err != nil {
		return out, err
	}
	bs, err := s.store.tripBookings(ctx, tx, t.ID, Pending, Approved, Confirmed)
	if err != nil {
		return out, err
	}
	for _, b := range bs {
		refund, err := s.cancelBookingTx(ctx, tx, b, by, reason)
		if err != nil {
			return out, err
		}
		out.refunded += refund
		out.cancelled = append(out.cancelled, b.PassengerID)
	}
	// The trip never ran, so nobody keeps a fee for leaving it.
	left, err := s.store.tripBookings(ctx, tx, t.ID, Cancelled)
	if err != nil {
		return out, err
	}
	for _, b := range left {
		if b.CancelFeeKobo == 0 {
			continue
		}
		if err := s.money.RefundPart(ctx, tx, b.ID, b.PassengerID, "late-cancel-fee", b.CancelFeeKobo); err != nil {
			return out, err
		}
		if err := s.store.setCancelFee(ctx, tx, b.ID, 0); err != nil {
			return out, err
		}
		out.refunded += b.CancelFeeKobo
	}
	return out, nil
}

// cancelBookingTx ends one booking the passenger didn't cancel themselves, and
// owes them everything they paid, which it returns. Call with the trip row
// locked. Money sent for a seat that isn't fully paid yet goes back when its
// payment closes (money.closeEnded), within a minute.
func (s *Service) cancelBookingTx(ctx context.Context, tx pgx.Tx, b Booking, by *string, reason string) (int64, error) {
	refund, err := s.store.cancelRefund(ctx, tx, b.ID)
	if err != nil {
		return 0, err
	}
	if _, err := s.store.moveBooking(ctx, tx, b.ID, b.Status, bookingChange{to: Cancelled, cancelledBy: by, reason: &reason}); err != nil {
		return 0, err
	}
	if b.Status != Confirmed {
		return refund, nil
	}
	return refund, s.money.Refund(ctx, tx, b.ID, b.PassengerID)
}

// afterCancel tells the passengers, and the driver too when it wasn't the
// driver who cancelled.
func (s *Service) afterCancel(e tripEnd, tellDriver bool) {
	if e.wasInProgress {
		s.track.end(e.driverID, e.tripID)
	}
	data := map[string]string{"trip_id": e.tripID, "reason": e.reason}
	for _, p := range e.cancelled {
		s.notify.Send(p, "trip.cancelled", data)
	}
	if tellDriver {
		s.notify.Send(e.driverID, "trip.cancelled", data)
	}
}

// ratesFor is the commission and refund rules a booking was made under, never
// the current ones. A booking with no saved version (made before they were kept
// in the database, and not yet stamped) gets the ones from the .env.
func (s *Service) ratesFor(ctx context.Context, q db.DBTX, b Booking) (pricing.Rates, error) {
	if b.RulesID == nil {
		return s.cfg.Rates, nil
	}
	r, err := s.rules.Get(ctx, q, *b.RulesID)
	if err != nil {
		return pricing.Rates{}, err
	}
	return r.Rates(s.cfg.Rates), nil
}

// isAdmin is true when the user has an admin title. It is read from the
// database: the token only carries the app role.
func (s *Service) isAdmin(ctx context.Context, userID string) bool {
	var yes bool
	if err := s.pool.QueryRow(ctx, `SELECT admin_role IS NOT NULL FROM users WHERE id = $1`, userID).Scan(&yes); err != nil {
		return false
	}
	return yes
}

// Trips run in daylight: they leave from 6 AM to 6 PM Lagos time and must
// arrive by 8 PM, so nobody is on the road long after dark.
const (
	firstDepartureMin = 6 * 60
	lastDepartureMin  = 18 * 60
	latestArrivalMin  = 20 * 60
)

const departureHoursMessage = "trips leave between 6 AM and 6 PM"

func departureMinute(t time.Time) int {
	l := t.In(lagos)
	return l.Hour()*60 + l.Minute()
}

// inDepartureHours: 6:00 to 18:00 Lagos time, inclusive.
func inDepartureHours(t time.Time) bool {
	m := departureMinute(t)
	return m >= firstDepartureMin && m <= lastDepartureMin && t.In(lagos).Second() == 0
}

// arrivesInTime refuses a trip that would arrive after 8 PM, saying when to
// leave instead.
func arrivesInTime(t time.Time, driveMinutes int) error {
	if departureMinute(t)+driveMinutes <= latestArrivalMin {
		return nil
	}
	latest := latestArrivalMin - driveMinutes
	if latest < firstDepartureMin {
		return httpx.BadRequest("night trips aren't supported, and this drive is too long to finish by 8 PM")
	}
	leave := time.Date(2000, 1, 1, latest/60, latest%60, 0, 0, time.UTC).Format("3:04 PM")
	return httpx.BadRequest(fmt.Sprintf("night trips aren't supported; for this drive leave by %s", leave))
}
