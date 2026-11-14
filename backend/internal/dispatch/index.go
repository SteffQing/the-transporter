// Package dispatch tracks where online drivers are, in memory.
//
// With a single API server there's no need for Redis: a mutex-guarded map is
// faster and uses no extra RAM. If you ever run more than one API instance,
// this is the piece to move to Redis GEO.
package dispatch

import (
	"sort"
	"sync"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/places"
)

type Location struct {
	Lat       float64   `json:"lat"`
	Lng       float64   `json:"lng"`
	UpdatedAt time.Time `json:"updated_at"`
}

type driverState struct {
	loc  Location
	busy bool // on a trip
}

type Candidate struct {
	DriverID  string
	DistanceM float64
}

type Index struct {
	mu        sync.RWMutex
	drivers   map[string]*driverState
	staleTime time.Duration
}

func NewIndex(staleTime time.Duration) *Index {
	return &Index{drivers: map[string]*driverState{}, staleTime: staleTime}
}

// GoOnline marks a driver available at a location.
func (i *Index) GoOnline(driverID string, lat, lng float64) {
	i.mu.Lock()
	defer i.mu.Unlock()
	d, ok := i.drivers[driverID]
	if !ok {
		d = &driverState{}
		i.drivers[driverID] = d
	}
	d.loc = Location{lat, lng, time.Now()}
}

func (i *Index) GoOffline(driverID string) {
	i.mu.Lock()
	defer i.mu.Unlock()
	delete(i.drivers, driverID)
}

// Update records a location ping. Pings from offline drivers are ignored.
func (i *Index) Update(driverID string, lat, lng float64) bool {
	i.mu.Lock()
	defer i.mu.Unlock()
	d, ok := i.drivers[driverID]
	if !ok {
		return false
	}
	d.loc = Location{lat, lng, time.Now()}
	return true
}

func (i *Index) SetBusy(driverID string, busy bool) {
	i.mu.Lock()
	defer i.mu.Unlock()
	if d, ok := i.drivers[driverID]; ok {
		d.busy = busy
	}
}

func (i *Index) Location(driverID string) (Location, bool) {
	i.mu.RLock()
	defer i.mu.RUnlock()
	d, ok := i.drivers[driverID]
	if !ok {
		return Location{}, false
	}
	return d.loc, true
}

func (i *Index) IsOnline(driverID string) bool {
	_, ok := i.Location(driverID)
	return ok
}

// Nearest returns free drivers within radius, closest first, skipping any in
// exclude and any whose last ping is older than staleTime.
func (i *Index) Nearest(lat, lng, radiusM float64, exclude map[string]bool) []Candidate {
	i.mu.RLock()
	defer i.mu.RUnlock()
	cutoff := time.Now().Add(-i.staleTime)
	var out []Candidate
	for id, d := range i.drivers {
		if d.busy || exclude[id] || d.loc.UpdatedAt.Before(cutoff) {
			continue
		}
		dist := places.HaversineM(lat, lng, d.loc.Lat, d.loc.Lng)
		if dist <= radiusM {
			out = append(out, Candidate{DriverID: id, DistanceM: dist})
		}
	}
	sort.Slice(out, func(a, b int) bool { return out[a].DistanceM < out[b].DistanceM })
	return out
}

// OnlineCount is the number of drivers currently online (for the dashboard).
func (i *Index) OnlineCount() int {
	i.mu.RLock()
	defer i.mu.RUnlock()
	return len(i.drivers)
}
