package trip

import (
	"context"
	"encoding/json"
	"sync"
	"testing"
	"time"
)

// sentEvent is one realtime event, as the hub would put it on the wire.
type sentEvent struct {
	to, typ string
	data    map[string]any
}

type wireNotifier struct {
	mu   sync.Mutex
	sent []sentEvent
}

func (n *wireNotifier) Send(userID, eventType string, data any) {
	raw, _ := json.Marshal(data)
	var m map[string]any
	_ = json.Unmarshal(raw, &m)
	n.mu.Lock()
	defer n.mu.Unlock()
	n.sent = append(n.sent, sentEvent{userID, eventType, m})
}

// liveService has a trip in progress already known to the tracker, so no
// database is needed to relay a position.
func liveService(riders ...string) (*Service, *wireNotifier) {
	n := &wireNotifier{}
	s := &Service{notify: n}
	s.track = newTracker(s)
	s.track.begin("driver-1", "trip-1", riders)
	return s, n
}

func TestDriverLocation_sendsWhenItWasTaken(t *testing.T) {
	s, n := liveService("rider-1", "rider-2")
	before := time.Now().UTC().Truncate(time.Second)
	s.DriverLocation(context.Background(), "driver-1", 7.8, 6.74)
	after := time.Now().UTC().Add(time.Second)

	if len(n.sent) != 2 {
		t.Fatalf("sent %d events, want one per rider", len(n.sent))
	}
	for _, e := range n.sent {
		if e.typ != "trip.location" {
			t.Fatalf("type = %q", e.typ)
		}
		if e.data["trip_id"] != "trip-1" || e.data["lat"] != 7.8 || e.data["lng"] != 6.74 {
			t.Fatalf("data = %v", e.data)
		}
		raw, ok := e.data["at"].(string)
		if !ok {
			t.Fatalf("no at in %v", e.data)
		}
		at, err := time.Parse(time.RFC3339Nano, raw)
		if err != nil {
			t.Fatalf("at %q is not RFC 3339: %v", raw, err)
		}
		if at.Before(before) || at.After(after) {
			t.Fatalf("at = %v, want between %v and %v", at, before, after)
		}
	}
	last := s.track.last("trip-1")
	if last == nil || last.Lat != 7.8 {
		t.Fatalf("last = %v, want the position just sent", last)
	}
	if got := last.At.UTC().Format(time.RFC3339Nano); got != n.sent[0].data["at"] {
		t.Fatalf("REST would say %s but the socket said %v", got, n.sent[0].data["at"])
	}
}

func TestDriverLocation_skipsRidersWhoLeft(t *testing.T) {
	s, n := liveService("rider-1", "rider-2")
	s.track.drop("trip-1", "rider-1")
	s.DriverLocation(context.Background(), "driver-1", 7.8, 6.74)
	if len(n.sent) != 1 || n.sent[0].to != "rider-2" {
		t.Fatalf("sent = %v, want only rider-2", n.sent)
	}
}

func TestDriverLocation_nothingOnceTheTripEnds(t *testing.T) {
	s, n := liveService("rider-1")
	s.track.end("driver-1", "trip-1")
	s.DriverLocation(context.Background(), "driver-1", 7.8, 6.74)
	if len(n.sent) != 0 {
		t.Fatalf("sent = %v after the trip ended", n.sent)
	}
	if s.track.last("trip-1") != nil {
		t.Fatal("an ended trip still has a position")
	}
}
