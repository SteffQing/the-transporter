package trip

import (
	"context"
	"slices"
	"sync"
	"time"
)

// Live tracking: while a trip is in progress, the driver's app streams its
// location over the WebSocket and we relay it to that trip's confirmed
// passengers. Kept in memory: one server, and only the latest point matters.

type Location struct {
	Lat float64   `json:"lat"`
	Lng float64   `json:"lng"`
	At  time.Time `json:"at"`
}

type liveTrip struct {
	tripID  string
	riders  []string
	lastLoc *Location
}

type tracker struct {
	svc      *Service
	mu       sync.Mutex
	byDriver map[string]*liveTrip // driverID -> their trip in progress (nil = none)
	byTrip   map[string]*liveTrip
}

func newTracker(s *Service) *tracker {
	return &tracker{svc: s, byDriver: map[string]*liveTrip{}, byTrip: map[string]*liveTrip{}}
}

func (t *tracker) begin(driverID, tripID string, riders []string) {
	t.mu.Lock()
	defer t.mu.Unlock()
	lt := &liveTrip{tripID: tripID, riders: riders}
	t.byDriver[driverID] = lt
	t.byTrip[tripID] = lt
}

func (t *tracker) end(driverID, tripID string) {
	t.mu.Lock()
	defer t.mu.Unlock()
	t.byDriver[driverID] = nil
	delete(t.byTrip, tripID)
}

// drop stops sending a trip's location to someone who is no longer on it.
func (t *tracker) drop(tripID, rider string) {
	t.mu.Lock()
	defer t.mu.Unlock()
	if lt := t.byTrip[tripID]; lt != nil {
		// A new slice: DriverLocation may still be reading the old one.
		lt.riders = slices.DeleteFunc(slices.Clone(lt.riders), func(id string) bool { return id == rider })
	}
}

func (t *tracker) last(tripID string) *Location {
	t.mu.Lock()
	defer t.mu.Unlock()
	if lt := t.byTrip[tripID]; lt != nil {
		return lt.lastLoc
	}
	return nil
}

// DriverLocation is called for every location ping a driver sends.
func (s *Service) DriverLocation(ctx context.Context, driverID string, lat, lng float64) {
	t := s.track
	t.mu.Lock()
	lt, known := t.byDriver[driverID]
	t.mu.Unlock()

	if !known {
		// First ping since a restart: find their trip in progress once.
		var tripID string
		err := s.pool.QueryRow(ctx, `SELECT id FROM trips WHERE driver_id = $1 AND status = 'in_progress' LIMIT 1`, driverID).Scan(&tripID)
		if err != nil {
			t.mu.Lock()
			t.byDriver[driverID] = nil
			t.mu.Unlock()
			return
		}
		bs, err := s.store.tripBookings(ctx, s.pool, tripID, Confirmed)
		if err != nil {
			return
		}
		riders := make([]string, len(bs))
		for i, b := range bs {
			riders[i] = b.PassengerID
		}
		t.begin(driverID, tripID, riders)
		t.mu.Lock()
		lt = t.byDriver[driverID]
		t.mu.Unlock()
	}
	if lt == nil {
		return // not on a trip right now
	}

	loc := &Location{Lat: lat, Lng: lng, At: time.Now()}
	t.mu.Lock()
	lt.lastLoc = loc
	riders := lt.riders
	t.mu.Unlock()
	// "at" says when the server had this position, so apps can tell a live
	// position from one that stopped updating.
	for _, r := range riders {
		s.notify.Send(r, "trip.location", map[string]any{"trip_id": lt.tripID, "lat": lat, "lng": lng, "at": loc.At.UTC()})
	}
}
