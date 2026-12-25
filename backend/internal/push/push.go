// Package push puts events on people's phones when the app is closed.
//
// It wraps the websocket hub: every event still goes to open sockets, and the
// ones worth interrupting someone for also go to Firebase. Push is a courtesy.
// It never blocks or fails a request, and the app never relies on it: every
// screen reads the truth over REST.
package push

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"strings"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// Live is where events go for people with the app open.
type Live interface {
	Send(userID, eventType string, data any)
}

type job struct {
	userID string
	msg    Message
}

type Service struct {
	pool *pgxpool.Pool
	live Live
	fcm  *FCM
	jobs chan job
}

const (
	workers  = 4
	waiting  = 256
	sendTime = 30 * time.Second
)

// New wraps live. A nil fcm turns push off; everything else is the same.
func New(pool *pgxpool.Pool, live Live, fcm *FCM) *Service {
	if fcm == nil {
		slog.Info("push notifications are off (FIREBASE_SERVICE_ACCOUNT_JSON is not set)")
	}
	return &Service{pool: pool, live: live, fcm: fcm, jobs: make(chan job, waiting)}
}

type words struct{ title, body string }

// What a phone shows. No names, codes or account numbers: a lock screen is
// public. Events missing here never leave the app (trip.location, for one).
var copyFor = map[string]words{
	"booking.requested":      {"New seat request", "Someone wants to join your trip. Open the app to answer."},
	"booking.approved":       {"Your seat is held", "Pay by bank transfer before the time runs out to keep it."},
	"booking.pay_soon":       {"About 10 minutes left to pay", "Send the transfer now to keep your seat."},
	"booking.declined":       {"Not this time", "The driver can't take you. There may be another ride going your way."},
	"booking.confirmed":      {"Seat confirmed", "The payment came in. Open the app for the details."},
	"booking.cancelled":      {"A booking was cancelled", "Open the app to see what changed."},
	"booking.released":       {"Your seat was released", "The payment didn't arrive in time. Anything you sent is yours to withdraw."},
	"booking.expired":        {"No answer from the driver", "Your request ran out. You haven't paid anything."},
	"booking.no_show":        {"Your driver is waiting", "They're at your pickup point and can't find you. You can still board."},
	"trip.started":           {"Your trip has started", "Your driver is on the way. Follow the car in the app."},
	"trip.completed":         {"Trip complete", "How was it? Open the app to rate it."},
	"trip.cancelled":         {"Trip cancelled", "This trip isn't going. Anything you paid is yours to withdraw."},
	"check.nin_approved":     {"Your ID is verified", "Your identity check passed."},
	"check.nin_rejected":     {"Send your ID again", "We couldn't approve it yet. Open the app to see why."},
	"check.licence_approved": {"Your licence is approved", "Your licence check passed."},
	"check.licence_rejected": {"Send your licence again", "We couldn't approve it yet. Open the app to see why."},
	"check.vehicle_approved": {"Your vehicle papers are approved", "Your vehicle check passed."},
	"check.vehicle_rejected": {"Send your vehicle papers again", "We couldn't approve them yet. Open the app to see why."},
	"driver.approved":        {"You're approved to drive", "All your checks passed. You can publish a trip now."},
	"withdrawal.sent":        {"Your money was sent", "Your withdrawal is on its way to your bank."},
	"withdrawal.sent_back":   {"Check your withdrawal", "We couldn't approve it yet. Open Refunds and payouts to see why."},
}

func channelFor(event string) string {
	if event == "booking.requested" {
		return "requests"
	}
	return "trips"
}

// Send tells open sockets now and queues a push. It never waits: when the
// queue is full the push is dropped, and the app still shows the change.
func (s *Service) Send(userID, eventType string, data any) {
	s.live.Send(userID, eventType, data)
	w, ok := copyFor[eventType]
	if !ok || (s.pool == nil && s.fcm == nil) {
		return
	}
	m := Message{Title: w.title, Body: w.body, Channel: channelFor(eventType), Data: map[string]string{"type": eventType}}
	for _, k := range []string{"booking_id", "trip_id"} {
		if v := field(data, k); v != "" {
			m.Data[k] = v
		}
	}
	select {
	case s.jobs <- job{userID, m}:
	default:
		slog.Warn("push: queue full, dropped", "event", eventType)
	}
}

// On says whether this server can push at all.
func (s *Service) On() bool { return s.fcm != nil }

// Alert pushes to the browsers of these admins. Unlike Send it never touches
// their phones or the bell in the app.
func (s *Service) Alert(userIDs []string, title, body, path string) {
	for _, id := range userIDs {
		select {
		case s.jobs <- job{id, Message{Title: title, Body: body, Path: path, Web: true, Data: map[string]string{"type": "admin.alert"}}}:
		default:
			slog.Warn("push: queue full, dropped", "event", "admin.alert")
		}
	}
}

func field(data any, key string) string {
	switch d := data.(type) {
	case map[string]string:
		return d[key]
	case map[string]any:
		v, _ := d[key].(string)
		return v
	}
	return ""
}

// Run sends until ctx ends. Start it once.
func (s *Service) Run(ctx context.Context) {
	for range workers {
		go func() {
			for {
				select {
				case <-ctx.Done():
					return
				case j := <-s.jobs:
					s.deliver(ctx, j)
				}
			}
		}()
	}
}

func (s *Service) deliver(ctx context.Context, j job) {
	ctx, cancel := context.WithTimeout(ctx, sendTime)
	defer cancel()
	platform := "web"
	if !j.msg.Web {
		platform = "android"
		s.toBell(ctx, j)
	}
	if s.fcm == nil {
		return
	}
	rows, err := s.pool.Query(ctx, `SELECT token FROM device_tokens WHERE user_id = $1 AND platform = $2 ORDER BY updated_at DESC LIMIT 10`, j.userID, platform)
	if err != nil {
		slog.Error("push: devices", "err", err)
		return
	}
	tokens, err := pgx.CollectRows(rows, pgx.RowTo[string])
	if err != nil {
		slog.Error("push: devices", "err", err)
		return
	}
	for _, t := range tokens {
		err := s.fcm.Send(ctx, t, j.msg)
		if errors.Is(err, errDeadToken) {
			_, err = s.pool.Exec(ctx, `DELETE FROM device_tokens WHERE token = $1`, t)
		}
		if err == nil && j.msg.Data["type"] == testEvent {
			slog.Info("push: Firebase took the test")
		}
		if err != nil {
			slog.Warn("push: not sent", "event", j.msg.Data["type"], "err", err)
		}
	}
}

func (s *Service) toBell(ctx context.Context, j job) {
	if err := s.save(ctx, j); err != nil {
		slog.Error("push: not saved", "event", j.msg.Data["type"], "err", err)
		return
	}
	s.live.Send(j.userID, "notification.new", map[string]string{})
}

// ---------- the phones ----------

func (s *Service) Routes(mux *http.ServeMux, g httpx.Guards) {
	mux.Handle("POST /v1/me/devices", g.User(httpx.Handler(s.addDevice)))
	mux.Handle("DELETE /v1/me/devices/{token}", g.User(httpx.Handler(s.removeDevice)))
	mux.Handle("GET /v1/me/notifications", g.User(httpx.Handler(s.inbox)))
	mux.Handle("POST /v1/me/notifications/read", g.User(httpx.Handler(s.read)))
	mux.Handle("POST /v1/me/notifications/test", g.User(httpx.Handler(s.test)))
}

func (s *Service) addDevice(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		Token    string `json:"token"`
		Platform string `json:"platform"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	if in.Token = strings.TrimSpace(in.Token); in.Token == "" || len(in.Token) > 4096 {
		return httpx.BadRequest("token is required")
	}
	if in.Platform != "android" && in.Platform != "web" {
		return httpx.BadRequest("platform must be android or web")
	}
	if _, err := s.pool.Exec(r.Context(), `INSERT INTO device_tokens (token, user_id, platform) VALUES ($1, $2, $3)
		ON CONFLICT (token) DO UPDATE SET user_id = EXCLUDED.user_id, platform = EXCLUDED.platform, updated_at = now()`,
		in.Token, httpx.Caller(r.Context()).UserID, in.Platform); err != nil {
		return err
	}
	w.WriteHeader(http.StatusNoContent)
	return nil
}

func (s *Service) removeDevice(w http.ResponseWriter, r *http.Request) error {
	// Only your own: a phone that has moved to someone else stays theirs.
	if _, err := s.pool.Exec(r.Context(), `DELETE FROM device_tokens WHERE token = $1 AND user_id = $2`,
		r.PathValue("token"), httpx.Caller(r.Context()).UserID); err != nil {
		return err
	}
	w.WriteHeader(http.StatusNoContent)
	return nil
}
