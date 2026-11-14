package trip

import (
	"context"
	"log/slog"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// Matching, kept deliberately simple for v1:
//
//  1. Offer the trip to the nearest free driver.
//  2. They have OfferTimeout to accept. While offered, they get no other offers.
//  3. Decline or timeout: offer it to the next nearest driver not yet tried.
//  4. Nobody left within range: cancel the trip and tell the rider.

type offer struct {
	driverID string
	tried    map[string]bool
	timer    *time.Timer
}

// OfferView is what the driver's app receives with a "trip.offer" event.
type OfferView struct {
	Trip            Trip   `json:"trip"`
	PickupName      string `json:"pickup_name"`
	DropoffName     string `json:"dropoff_name"`
	DistanceToPickM int    `json:"distance_to_pickup_m"`
	ExpiresInS      int    `json:"expires_in_s"`
}

// offerNext offers the trip to the next nearest driver. Runs in the background.
func (s *Service) offerNext(tripID string, tried map[string]bool) {
	ctx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
	defer cancel()
	if tried == nil {
		tried = map[string]bool{}
	}

	t, err := s.store.get(ctx, tripID)
	if err != nil || t.Status != Requested {
		return // cancelled or gone in the meantime
	}
	pickup, err := s.places.Store.Get(ctx, t.PickupPointID)
	if err != nil {
		slog.Error("offer: load pickup", "trip", tripID, "err", err)
		return
	}

	candidates := s.index.Nearest(pickup.Lat, pickup.Lng, s.cfg.MatchRadiusM, tried)
	if len(candidates) == 0 {
		s.noDriversFound(ctx, t)
		return
	}
	c := candidates[0]
	tried[c.DriverID] = true

	dropoff, err := s.places.Store.Get(ctx, t.DropoffPointID)
	if err != nil {
		slog.Error("offer: load dropoff", "trip", tripID, "err", err)
		return
	}

	s.mu.Lock()
	s.index.SetBusy(c.DriverID, true) // reserved while the offer is open
	s.offers[tripID] = &offer{
		driverID: c.DriverID,
		tried:    tried,
		timer:    time.AfterFunc(s.cfg.OfferTimeout, func() { s.offerLapsed(tripID, c.DriverID) }),
	}
	s.mu.Unlock()

	s.notify.Send(c.DriverID, "trip.offer", OfferView{
		Trip: t, PickupName: pickup.Name, DropoffName: dropoff.Name,
		DistanceToPickM: int(c.DistanceM), ExpiresInS: int(s.cfg.OfferTimeout.Seconds()),
	})
}

// takeOffer removes and returns the open offer if it belongs to driverID.
func (s *Service) takeOffer(tripID, driverID string) (*offer, bool) {
	s.mu.Lock()
	defer s.mu.Unlock()
	o, ok := s.offers[tripID]
	if !ok || o.driverID != driverID {
		return nil, false
	}
	o.timer.Stop()
	delete(s.offers, tripID)
	return o, true
}

// Accept assigns the trip to the driver it was offered to.
func (s *Service) Accept(ctx context.Context, driverID, tripID string) (TripView, error) {
	if _, ok := s.takeOffer(tripID, driverID); !ok {
		return TripView{}, httpx.Conflict("this offer has expired")
	}
	t, err := s.store.transition(ctx, s.pool, tripID, change{
		from: Requested, to: Matched, actorID: &driverID, driverID: &driverID,
	})
	if err != nil {
		s.index.SetBusy(driverID, false) // rider cancelled first
		return TripView{}, err
	}
	s.mu.Lock()
	s.riders[driverID] = t.RiderID
	s.mu.Unlock()

	view, err := s.Get(ctx, httpx.Identity{UserID: driverID}, tripID)
	if err != nil {
		return view, err
	}
	s.notify.Send(t.RiderID, "trip.matched", view)
	return view, nil
}

// Decline passes the trip on to the next driver.
func (s *Service) Decline(driverID, tripID string) error {
	o, ok := s.takeOffer(tripID, driverID)
	if !ok {
		return httpx.Conflict("this offer has expired")
	}
	s.index.SetBusy(driverID, false)
	go s.offerNext(tripID, o.tried)
	return nil
}

func (s *Service) offerLapsed(tripID, driverID string) {
	o, ok := s.takeOffer(tripID, driverID)
	if !ok {
		return // accepted or declined just in time
	}
	s.index.SetBusy(driverID, false)
	s.notify.Send(driverID, "trip.offer_expired", map[string]string{"trip_id": tripID})
	s.offerNext(tripID, o.tried)
}

// withdrawOffer drops an open offer when the rider cancels.
func (s *Service) withdrawOffer(tripID string) {
	s.mu.Lock()
	o, ok := s.offers[tripID]
	if ok {
		o.timer.Stop()
		delete(s.offers, tripID)
	}
	s.mu.Unlock()
	if ok {
		s.index.SetBusy(o.driverID, false)
		s.notify.Send(o.driverID, "trip.offer_expired", map[string]string{"trip_id": tripID})
	}
}

func (s *Service) noDriversFound(ctx context.Context, t Trip) {
	reason := "no drivers available nearby"
	t, err := s.store.transition(ctx, s.pool, t.ID, change{from: Requested, to: Cancelled, cancelReason: &reason})
	if err != nil {
		return
	}
	s.notify.Send(t.RiderID, "trip.no_drivers", t)
}
