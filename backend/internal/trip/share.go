package trip

import (
	"context"
	"crypto/rand"
	"encoding/base64"
	"net/http"
	"strings"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// "Share my trip": a passenger with a paid seat gets a link to send to someone
// they trust. The link opens a page on the landing site that asks
// GET /v1/share/{token} every few seconds: no account, and only what that
// person needs to meet or follow the car. It ends by itself when the trip
// ends or the booking stops being paid, and the passenger can stop it.

// Share is the passenger's link.
type Share struct {
	Token string `json:"token"`
	URL   string `json:"url"`
}

// SharedTrip is everything the public page shows. Nothing about the passenger
// is in it, and only the driver's first name.
type SharedTrip struct {
	// "not_left" (the car hasn't set off), "to_pickup" (on the road, not yet
	// boarded) or "on_board".
	Status     string     `json:"status"`
	DriverName string     `json:"driver_name"`
	Vehicle    string     `json:"vehicle"` // "Silver Toyota Corolla"
	Plate      string     `json:"plate"`
	Pickup     SharedStop `json:"pickup"`
	Dropoff    SharedStop `json:"dropoff"`
	// Where the car was and when the server had it; nil before the car sets off
	// or until its first position. The page says how old it is from Now, the
	// server's clock, so a wrong phone clock can't make an old position look live.
	Location *Location `json:"location"`
	Now      time.Time `json:"now"`
}

type SharedStop struct {
	Name string    `json:"name"`
	Lat  float64   `json:"lat"`
	Lng  float64   `json:"lng"`
	At   time.Time `json:"at"`
}

var errShareEnded = &httpx.Error{Status: http.StatusGone, Code: "share_ended", Message: "This trip has ended or is no longer shared."}

func (s *Service) shareURL(token string) string { return s.cfg.ShareURL + "#" + token }

// sharable is whether a booking can be followed now: paid, and the trip not over.
func sharable(b Booking, t Trip) bool {
	return b.Status == Confirmed && (t.Status == Published || t.Status == InProgress)
}

// ownBooking loads a booking and its trip for its passenger; anyone else gets
// the same "not found" as for a booking that doesn't exist.
func (s *Service) ownBooking(ctx context.Context, passengerID, bookingID string) (Booking, Trip, error) {
	b, err := s.store.getBooking(ctx, s.pool, bookingID, false)
	if err != nil {
		return b, Trip{}, err
	}
	if b.PassengerID != passengerID {
		return b, Trip{}, httpx.NotFound("booking not found")
	}
	t, err := s.store.getTrip(ctx, s.pool, b.TripID, false)
	return b, t, err
}

// ShareTrip gives the booking's live link, making one the first time.
func (s *Service) ShareTrip(ctx context.Context, passengerID, bookingID string) (Share, error) {
	b, t, err := s.ownBooking(ctx, passengerID, bookingID)
	if err != nil {
		return Share{}, err
	}
	if !sharable(b, t) {
		return Share{}, httpx.Conflict("you can share a trip once your seat is paid, until the trip ends")
	}
	raw := make([]byte, 16)
	if _, err := rand.Read(raw); err != nil {
		return Share{}, err
	}
	fresh := base64.RawURLEncoding.EncodeToString(raw)
	if _, err := s.pool.Exec(ctx, `INSERT INTO trip_shares (token, booking_id) VALUES ($1, $2)
		ON CONFLICT (booking_id) WHERE stopped_at IS NULL DO NOTHING`, fresh, b.ID); err != nil {
		return Share{}, err
	}
	var token string
	if err := s.pool.QueryRow(ctx, `SELECT token FROM trip_shares WHERE booking_id = $1 AND stopped_at IS NULL`, b.ID).Scan(&token); err != nil {
		return Share{}, err
	}
	return Share{Token: token, URL: s.shareURL(token)}, nil
}

// StopSharing ends the booking's live link. Stopping twice is harmless.
func (s *Service) StopSharing(ctx context.Context, passengerID, bookingID string) error {
	if _, _, err := s.ownBooking(ctx, passengerID, bookingID); err != nil {
		return err
	}
	_, err := s.pool.Exec(ctx, `UPDATE trip_shares SET stopped_at = now() WHERE booking_id = $1 AND stopped_at IS NULL`, bookingID)
	return err
}

// liveShare is the booking's live link for its passenger, or nil.
func (s *Service) liveShare(ctx context.Context, bookingID string) (*string, error) {
	var token string
	err := s.pool.QueryRow(ctx, `SELECT token FROM trip_shares WHERE booking_id = $1 AND stopped_at IS NULL`, bookingID).Scan(&token)
	if db.IsNoRows(err) {
		return nil, nil
	}
	if err != nil {
		return nil, err
	}
	u := s.shareURL(token)
	return &u, nil
}

// SharedTrip is what a link shows, for anyone who has it.
func (s *Service) SharedTrip(ctx context.Context, token string) (SharedTrip, error) {
	var bookingID string
	var stopped *time.Time
	err := s.pool.QueryRow(ctx, `SELECT booking_id, stopped_at FROM trip_shares WHERE token = $1`, token).Scan(&bookingID, &stopped)
	if db.IsNoRows(err) {
		return SharedTrip{}, httpx.NotFound("This link isn't right. Ask for it again.")
	}
	if err != nil {
		return SharedTrip{}, err
	}
	if stopped != nil {
		return SharedTrip{}, errShareEnded
	}
	b, err := s.store.getBooking(ctx, s.pool, bookingID, false)
	if err != nil {
		return SharedTrip{}, err
	}
	t, err := s.store.getTrip(ctx, s.pool, b.TripID, false)
	if err != nil {
		return SharedTrip{}, err
	}
	if !sharable(b, t) {
		return SharedTrip{}, errShareEnded
	}
	cards, err := s.store.driverCards(ctx, []string{t.DriverID})
	if err != nil {
		return SharedTrip{}, err
	}
	d := cards[t.DriverID]
	out := SharedTrip{
		Status:     "not_left",
		DriverName: strings.Fields(d.Name + " Driver")[0],
		Vehicle:    strings.Join(strings.Fields(d.VehicleColor+" "+d.VehicleMake+" "+d.VehicleModel), " "),
		Plate:      d.PlateNumber,
		Pickup:     SharedStop{b.BoardName, b.BoardLat, b.BoardLng, b.BoardAt},
		Dropoff:    SharedStop{b.AlightName, b.AlightLat, b.AlightLng, b.AlightAt},
		Now:        time.Now().UTC(),
	}
	if t.Status == InProgress {
		out.Status = "to_pickup"
		if b.BoardedAt != nil {
			out.Status = "on_board"
		}
		if loc := s.track.last(t.ID); loc != nil {
			l := *loc
			l.At = l.At.UTC()
			out.Location = &l
		}
	}
	return out, nil
}

func (h *Handler) share(w http.ResponseWriter, r *http.Request) error {
	sh, err := h.svc.ShareTrip(r.Context(), caller(r).UserID, r.PathValue("id"))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, sh)
}

func (h *Handler) stopSharing(w http.ResponseWriter, r *http.Request) error {
	if err := h.svc.StopSharing(r.Context(), caller(r).UserID, r.PathValue("id")); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]bool{"stopped": true})
}

// sharedTrip is public: the token is the key. Any site may read it (no cookies
// or tokens are involved), and nothing is cached, since the car moves.
func (h *Handler) sharedTrip(w http.ResponseWriter, r *http.Request) error {
	w.Header().Set("Access-Control-Allow-Origin", "*")
	w.Header().Set("Cache-Control", "no-store")
	w.Header().Set("Referrer-Policy", "no-referrer")
	st, err := h.svc.SharedTrip(r.Context(), r.PathValue("token"))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, st)
}
