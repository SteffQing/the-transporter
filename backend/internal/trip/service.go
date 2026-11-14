// Package trip runs the ride lifecycle: request, offer to drivers, accept,
// arrive, start, complete or cancel, plus settling payment.
package trip

import (
	"context"
	"sync"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/dispatch"
	"github.com/steffqing/the-transporter/backend/internal/places"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/wallet"
)

// Notifier pushes realtime events to a user's apps (the realtime hub).
type Notifier interface {
	Send(userID, eventType string, data any)
}

type Config struct {
	MatchRadiusM float64
	OfferTimeout time.Duration
}

type Service struct {
	cfg    Config
	pool   *pgxpool.Pool
	store  *store
	places *places.Service
	wallet *wallet.Service
	index  *dispatch.Index
	notify Notifier

	mu     sync.Mutex
	offers map[string]*offer // tripID -> current offer
	riders map[string]string // driverID -> rider on their active trip ("" = none)
}

func NewService(cfg Config, pool *pgxpool.Pool, pl *places.Service, w *wallet.Service, idx *dispatch.Index, n Notifier) *Service {
	return &Service{
		cfg: cfg, pool: pool, store: &store{pool}, places: pl, wallet: w, index: idx, notify: n,
		offers: map[string]*offer{}, riders: map[string]string{},
	}
}

type RequestInput struct {
	PickupPointID  int64  `json:"pickup_point_id"`
	DropoffPointID int64  `json:"dropoff_point_id"`
	Seats          int    `json:"seats"`
	PaymentMethod  string `json:"payment_method"` // "wallet" or "cash"
}

// Request creates a trip and starts offering it to nearby drivers.
func (s *Service) Request(ctx context.Context, riderID string, in RequestInput) (Trip, error) {
	if in.Seats == 0 {
		in.Seats = 1
	}
	if in.PaymentMethod != "wallet" && in.PaymentMethod != "cash" {
		return Trip{}, httpx.BadRequest(`payment_method must be "wallet" or "cash"`)
	}
	quote, err := s.places.Quote(ctx, in.PickupPointID, in.DropoffPointID, in.Seats)
	if err != nil {
		return Trip{}, err
	}
	if in.PaymentMethod == "wallet" {
		bal, err := s.wallet.Balance(ctx, riderID)
		if err != nil {
			return Trip{}, err
		}
		if bal < quote.FareKobo {
			return Trip{}, wallet.ErrInsufficientFunds
		}
	}
	t, err := s.store.insert(ctx, Trip{
		RiderID: riderID, PickupPointID: in.PickupPointID, DropoffPointID: in.DropoffPointID,
		Seats: in.Seats, FareKobo: quote.FareKobo, PaymentMethod: in.PaymentMethod,
	})
	if err != nil {
		return Trip{}, err
	}
	go s.offerNext(t.ID, nil)
	return t, nil
}

// TripView is a trip plus its driver's details, once one is assigned.
type TripView struct {
	Trip
	Driver         *DriverInfo        `json:"driver,omitempty"`
	DriverLocation *dispatch.Location `json:"driver_location,omitempty"`
}

func (s *Service) Get(ctx context.Context, caller httpx.Identity, id string) (TripView, error) {
	t, err := s.store.get(ctx, id)
	if err != nil {
		return TripView{}, err
	}
	isDriver := t.DriverID != nil && *t.DriverID == caller.UserID
	if t.RiderID != caller.UserID && !isDriver && caller.Role != "admin" {
		return TripView{}, httpx.NotFound("trip not found")
	}
	v := TripView{Trip: t}
	if t.DriverID != nil {
		d, err := s.store.driverInfo(ctx, *t.DriverID)
		if err != nil {
			return v, err
		}
		v.Driver = &d
		if t.Status.Open() {
			if loc, ok := s.index.Location(*t.DriverID); ok {
				v.DriverLocation = &loc
			}
		}
	}
	return v, nil
}

func (s *Service) History(ctx context.Context, caller httpx.Identity) ([]Trip, error) {
	return s.store.list(ctx, caller.UserID, caller.Role == "driver", "", 50)
}

func (s *Service) AdminList(ctx context.Context, status string) ([]Trip, error) {
	return s.store.list(ctx, "", false, status, 100)
}

// ---------- driver actions ----------

func (s *Service) Arrive(ctx context.Context, driverID, tripID string) (Trip, error) {
	t, err := s.advance(ctx, s.pool, driverID, tripID, Arrive)
	if err == nil {
		s.notify.Send(t.RiderID, "trip.driver_arrived", t)
	}
	return t, err
}

func (s *Service) Start(ctx context.Context, driverID, tripID string) (Trip, error) {
	t, err := s.advance(ctx, s.pool, driverID, tripID, Start)
	if err == nil {
		s.notify.Send(t.RiderID, "trip.started", t)
	}
	return t, err
}

// Complete ends the trip and, for wallet trips, moves the money in the same
// transaction, so a trip is never completed without being paid (or vice versa).
func (s *Service) Complete(ctx context.Context, driverID, tripID string) (Trip, error) {
	var t Trip
	err := db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		var err error
		if t, err = s.advance(ctx, tx, driverID, tripID, Complete); err != nil {
			return err
		}
		if t.PaymentMethod == "wallet" {
			return s.wallet.SettleTrip(ctx, tx, t.ID, t.RiderID, driverID, t.FareKobo)
		}
		// TODO(cash): record the platform's commission as a debt on the driver.
		return nil
	})
	if err != nil {
		return t, err
	}
	s.releaseDriver(driverID)
	s.notify.Send(t.RiderID, "trip.completed", t)
	return t, nil
}

// advance applies a driver action to the driver's own trip.
func (s *Service) advance(ctx context.Context, q db.DBTX, driverID, tripID string, a Action) (Trip, error) {
	t, err := s.store.get(ctx, tripID)
	if err != nil {
		return t, err
	}
	if t.DriverID == nil || *t.DriverID != driverID {
		return t, httpx.NotFound("trip not found")
	}
	to, err := Next(t.Status, a)
	if err != nil {
		return t, httpx.Conflict(err.Error())
	}
	return s.store.transition(ctx, q, tripID, change{from: t.Status, to: to, actorID: &driverID})
}

// ---------- cancelling ----------

func (s *Service) Cancel(ctx context.Context, caller httpx.Identity, tripID, reason string) (Trip, error) {
	t, err := s.store.get(ctx, tripID)
	if err != nil {
		return t, err
	}
	isRider := t.RiderID == caller.UserID
	isDriver := t.DriverID != nil && *t.DriverID == caller.UserID
	switch {
	case isRider && riderMayCancel(t.Status):
	case isDriver && driverMayCancel(t.Status):
	case isRider || isDriver:
		return t, httpx.Conflict("this trip can no longer be cancelled")
	default:
		return t, httpx.NotFound("trip not found")
	}

	if reason == "" {
		reason = "cancelled by " + map[bool]string{true: "rider", false: "driver"}[isRider]
	}
	t, err = s.store.transition(ctx, s.pool, tripID, change{
		from: t.Status, to: Cancelled, actorID: &caller.UserID, cancelReason: &reason,
	})
	if err != nil {
		return t, err
	}
	s.withdrawOffer(tripID)
	if t.DriverID != nil {
		s.releaseDriver(*t.DriverID)
	}
	if isRider && t.DriverID != nil {
		s.notify.Send(*t.DriverID, "trip.cancelled", t)
	}
	if isDriver {
		s.notify.Send(t.RiderID, "trip.cancelled", t)
	}
	return t, nil
}

// ---------- live location ----------

// ForwardDriverLocation relays a driver's ping to the rider on their trip.
func (s *Service) ForwardDriverLocation(ctx context.Context, driverID string, lat, lng float64) {
	s.mu.Lock()
	riderID, known := s.riders[driverID]
	s.mu.Unlock()
	if !known {
		// First ping since restart (or since the trip changed): look it up once.
		t, ok, err := s.store.openForDriver(ctx, driverID)
		if err != nil {
			return
		}
		if ok {
			riderID = t.RiderID
		}
		s.mu.Lock()
		s.riders[driverID] = riderID
		s.mu.Unlock()
	}
	if riderID != "" {
		s.notify.Send(riderID, "driver.location", map[string]float64{"lat": lat, "lng": lng})
	}
}

// releaseDriver frees a driver for new offers after a trip ends.
func (s *Service) releaseDriver(driverID string) {
	s.index.SetBusy(driverID, false)
	s.mu.Lock()
	s.riders[driverID] = ""
	s.mu.Unlock()
}
