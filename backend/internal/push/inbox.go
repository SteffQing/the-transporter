package push

import (
	"context"
	"net/http"
	"time"

	"github.com/jackc/pgx/v5"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

const (
	keepFor   = 90 // days
	listed    = 50
	testEvent = "test"
	testDelay = 5 * time.Second // long enough to leave the app
)

// Notification is one line behind the bell.
type Notification struct {
	ID        int64     `json:"id"`
	Type      string    `json:"type"`
	Title     string    `json:"title"`
	Body      string    `json:"body"`
	BookingID *string   `json:"booking_id"`
	TripID    *string   `json:"trip_id"`
	Read      bool      `json:"read"`
	CreatedAt time.Time `json:"created_at"`
}

func (s *Service) save(ctx context.Context, j job) error {
	if _, err := s.pool.Exec(ctx, `INSERT INTO notifications (user_id, type, title, body, booking_id, trip_id)
		VALUES ($1, $2, $3, $4, NULLIF($5, ''), NULLIF($6, ''))`,
		j.userID, j.msg.Data["type"], j.msg.Title, j.msg.Body, j.msg.Data["booking_id"], j.msg.Data["trip_id"]); err != nil {
		return err
	}
	_, err := s.pool.Exec(ctx, `DELETE FROM notifications WHERE user_id = $1 AND created_at < now() - make_interval(days => $2)`, j.userID, keepFor)
	return err
}

func (s *Service) inbox(w http.ResponseWriter, r *http.Request) error {
	id := httpx.Caller(r.Context()).UserID
	rows, err := s.pool.Query(r.Context(), `SELECT id, type, title, body, booking_id, trip_id, read_at IS NOT NULL, created_at
		FROM notifications WHERE user_id = $1 ORDER BY id DESC LIMIT $2`, id, listed)
	if err != nil {
		return err
	}
	list, err := pgx.CollectRows(rows, pgx.RowToStructByPos[Notification])
	if err != nil {
		return err
	}
	if list == nil {
		list = []Notification{}
	}
	var unread int
	if err := s.pool.QueryRow(r.Context(), `SELECT count(*) FROM notifications WHERE user_id = $1 AND read_at IS NULL`, id).Scan(&unread); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"notifications": list, "unread": unread})
}

func (s *Service) read(w http.ResponseWriter, r *http.Request) error {
	if _, err := s.pool.Exec(r.Context(), `UPDATE notifications SET read_at = now() WHERE user_id = $1 AND read_at IS NULL`,
		httpx.Caller(r.Context()).UserID); err != nil {
		return err
	}
	w.WriteHeader(http.StatusNoContent)
	return nil
}

// test sends one to the caller's own phones, and says what is missing if it can't.
func (s *Service) test(w http.ResponseWriter, r *http.Request) error {
	id := httpx.Caller(r.Context()).UserID
	if s.fcm == nil {
		return httpx.Conflict("push is off on the server: FIREBASE_SERVICE_ACCOUNT_JSON isn't set")
	}
	var phones, recent int
	if err := s.pool.QueryRow(r.Context(), `SELECT (SELECT count(*) FROM device_tokens WHERE user_id = $1 AND platform = 'android'),
		(SELECT count(*) FROM notifications WHERE user_id = $1 AND type = $2 AND created_at > now() - interval '15 seconds')`,
		id, testEvent).Scan(&phones, &recent); err != nil {
		return err
	}
	if phones == 0 {
		return httpx.Conflict("this phone isn't set up for notifications yet. Sign out, sign in and try again")
	}
	if recent > 0 {
		return httpx.TooMany("one was just sent. Wait a moment and try again")
	}
	time.AfterFunc(testDelay, func() {
		select {
		case s.jobs <- job{id, Message{Title: "Notifications work", Body: "This is what trip updates will look like.",
			Channel: "trips", Data: map[string]string{"type": testEvent}}}:
		default:
		}
	})
	w.WriteHeader(http.StatusNoContent)
	return nil
}
