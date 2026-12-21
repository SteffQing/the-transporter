// Package support is the conversation between people and our own team: they
// write from the app, we answer from the admin.
package support

import (
	"context"
	"errors"
	"log/slog"
	"net/http"
	"strconv"
	"strings"
	"time"
	"unicode/utf8"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/mail"
)

const (
	maxText    = 2000
	maxPerHour = 30
)

type Notifier interface {
	Send(userID, eventType string, data any)
}

type Handler struct {
	pool            *pgxpool.Pool
	notify          Notifier
	mail            mail.Sender
	email, whatsapp string
}

func NewHandler(pool *pgxpool.Pool, notify Notifier, mailer mail.Sender, email, whatsapp string) *Handler {
	return &Handler{pool, notify, mailer, email, whatsapp}
}

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	mux.Handle("GET /v1/support", httpx.Handler(h.contacts))
	mux.Handle("GET /v1/me/cases", g.User(httpx.Handler(h.mine)))
	mux.Handle("POST /v1/me/cases", g.User(httpx.Handler(h.open)))
	mux.Handle("GET /v1/me/cases/{id}", g.User(httpx.Handler(h.one)))
	mux.Handle("POST /v1/me/cases/{id}/messages", g.User(httpx.Handler(h.write)))
	mux.Handle("GET /v1/admin/cases", g.Admin(httpx.Handler(h.queue)))
	mux.Handle("GET /v1/admin/cases/{id}", g.Admin(httpx.Handler(h.adminOne)))
	mux.Handle("POST /v1/admin/cases/{id}/messages", g.Admin(httpx.Handler(h.answer)))
	mux.Handle("POST /v1/admin/cases/{id}/close", g.Admin(httpx.Handler(h.close)))
}

type Case struct {
	ID          int64     `json:"id"`
	Status      string    `json:"status"`
	BookingID   *string   `json:"booking_id"`
	TripID      *string   `json:"trip_id"`
	About       *string   `json:"about"` // the route, when it is about a trip
	LastMessage string    `json:"last_message"`
	LastFromUs  bool      `json:"last_from_us"`
	UpdatedAt   time.Time `json:"updated_at"`
	UserID      string    `json:"user_id"`
	FullName    string    `json:"full_name"`
	Email       string    `json:"email"`
	Phone       *string   `json:"phone"`
}

type Message struct {
	ID        int64     `json:"id"`
	FromUs    bool      `json:"from_us"`
	Body      string    `json:"body"`
	CreatedAt time.Time `json:"created_at"`
}

const caseSQL = `SELECT c.id, c.status, c.booking_id::text, c.trip_id::text,
		COALESCE(b.board_name || ' to ' || b.alight_name,
			(SELECT (array_agg(s.name ORDER BY s.seq))[1] || ' to ' || (array_agg(s.name ORDER BY s.seq DESC))[1]
			 FROM trip_stops s WHERE s.trip_id = c.trip_id)),
		m.body, m.from_us, c.updated_at, u.id::text, u.full_name, u.email, u.phone
	FROM support_cases c
	JOIN users u ON u.id = c.user_id
	LEFT JOIN bookings b ON b.id = c.booking_id
	JOIN LATERAL (SELECT body, from_us FROM support_messages WHERE case_id = c.id ORDER BY id DESC LIMIT 1) m ON true `

func (h *Handler) contacts(w http.ResponseWriter, _ *http.Request) error {
	return httpx.JSON(w, http.StatusOK, map[string]string{"email": h.email, "whatsapp": h.whatsapp})
}

func (h *Handler) list(w http.ResponseWriter, r *http.Request, rest string, args ...any) error {
	rows, err := h.pool.Query(r.Context(), caseSQL+rest, args...)
	if err != nil {
		return err
	}
	cases, err := pgx.CollectRows(rows, pgx.RowToStructByPos[Case])
	if err != nil {
		return err
	}
	if cases == nil {
		cases = []Case{}
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"cases": cases})
}

func (h *Handler) mine(w http.ResponseWriter, r *http.Request) error {
	return h.list(w, r, `WHERE c.user_id = $1 ORDER BY c.updated_at DESC LIMIT 50`, httpx.Caller(r.Context()).UserID)
}

// Waiting for us first, oldest first; then the ones we answered; then closed.
func (h *Handler) queue(w http.ResponseWriter, r *http.Request) error {
	return h.list(w, r, `ORDER BY c.status = 'closed', m.from_us, CASE WHEN c.status = 'open' AND NOT m.from_us THEN c.updated_at END, c.updated_at DESC LIMIT 200`)
}

func caseID(r *http.Request) (int64, error) {
	id, err := strconv.ParseInt(r.PathValue("id"), 10, 64)
	if err != nil {
		return 0, httpx.NotFound("case not found")
	}
	return id, nil
}

func (h *Handler) one(w http.ResponseWriter, r *http.Request) error {
	id, err := caseID(r)
	if err != nil {
		return err
	}
	return h.show(w, r, http.StatusOK, id, httpx.Caller(r.Context()).UserID)
}

func (h *Handler) adminOne(w http.ResponseWriter, r *http.Request) error {
	id, err := caseID(r)
	if err != nil {
		return err
	}
	return h.show(w, r, http.StatusOK, id, "")
}

// show writes a case and its messages. An owner limits it to their own.
func (h *Handler) show(w http.ResponseWriter, r *http.Request, status int, id int64, owner string) error {
	rows, err := h.pool.Query(r.Context(), caseSQL+`WHERE c.id = $1 AND ($2 = '' OR c.user_id::text = $2)`, id, owner)
	if err != nil {
		return err
	}
	c, err := pgx.CollectExactlyOneRow(rows, pgx.RowToStructByPos[Case])
	if errors.Is(err, pgx.ErrNoRows) {
		return httpx.NotFound("case not found")
	}
	if err != nil {
		return err
	}
	rows, err = h.pool.Query(r.Context(), `SELECT id, from_us, body, created_at FROM support_messages WHERE case_id = $1 ORDER BY id`, id)
	if err != nil {
		return err
	}
	msgs, err := pgx.CollectRows(rows, pgx.RowToStructByPos[Message])
	if err != nil {
		return err
	}
	return httpx.JSON(w, status, map[string]any{"case": c, "messages": msgs})
}

func clean(text string) (string, error) {
	text = strings.TrimSpace(text)
	if text == "" {
		return "", httpx.BadRequest("write a message first")
	}
	if utf8.RuneCountInString(text) > maxText {
		return "", httpx.BadRequest("that message is too long. Keep it under 2,000 characters")
	}
	return text, nil
}

func (h *Handler) notTooMany(ctx context.Context, userID string) error {
	var n int
	if err := h.pool.QueryRow(ctx, `SELECT count(*) FROM support_messages WHERE author_id = $1 AND NOT from_us AND created_at > now() - interval '1 hour'`, userID).Scan(&n); err != nil {
		return err
	}
	if n >= maxPerHour {
		return httpx.TooMany("that's a lot of messages. We have them, and we'll answer soon")
	}
	return nil
}

func (h *Handler) open(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		BookingID string `json:"booking_id"`
		TripID    string `json:"trip_id"`
		Text      string `json:"text"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	text, err := clean(in.Text)
	if err != nil {
		return err
	}
	ctx, user := r.Context(), httpx.Caller(r.Context()).UserID
	if err := h.notTooMany(ctx, user); err != nil {
		return err
	}
	// Only a ride of their own: as a passenger, or as the driver.
	var booking, trip *string
	if in.BookingID != "" || in.TripID != "" {
		sql, ref := `SELECT id::text, trip_id::text FROM bookings WHERE id::text = $1 AND passenger_id = $2`, in.BookingID
		if in.BookingID == "" {
			sql, ref = `SELECT NULL::text, id::text FROM trips WHERE id::text = $1 AND driver_id = $2`, in.TripID
		}
		err := h.pool.QueryRow(ctx, sql, ref, user).Scan(&booking, &trip)
		if errors.Is(err, pgx.ErrNoRows) {
			return httpx.NotFound("trip not found")
		}
		if err != nil {
			return err
		}
	}
	var id int64
	err = pgx.BeginFunc(ctx, h.pool, func(tx pgx.Tx) error {
		if err := tx.QueryRow(ctx, `INSERT INTO support_cases (user_id, booking_id, trip_id) VALUES ($1, $2, $3) RETURNING id`, user, booking, trip).Scan(&id); err != nil {
			return err
		}
		_, err := tx.Exec(ctx, `INSERT INTO support_messages (case_id, author_id, from_us, body) VALUES ($1, $2, false, $3)`, id, user, text)
		return err
	})
	if err != nil {
		return err
	}
	h.tellTeam(ctx)
	return h.show(w, r, http.StatusCreated, id, user)
}

// add saves a message and opens the case again. It returns whose case it is.
func (h *Handler) add(ctx context.Context, id int64, author, owner, text string, fromUs bool) (user string, err error) {
	err = pgx.BeginFunc(ctx, h.pool, func(tx pgx.Tx) error {
		err := tx.QueryRow(ctx, `UPDATE support_cases SET status = 'open', updated_at = now()
			WHERE id = $1 AND ($2 = '' OR user_id::text = $2) RETURNING user_id::text`, id, owner).Scan(&user)
		if errors.Is(err, pgx.ErrNoRows) {
			return httpx.NotFound("case not found")
		}
		if err != nil {
			return err
		}
		_, err = tx.Exec(ctx, `INSERT INTO support_messages (case_id, author_id, from_us, body) VALUES ($1, $2, $3, $4)`, id, author, fromUs, text)
		return err
	})
	return user, err
}

// tellTeam pushes to every admin signed in on the app, and emails the support
// address when there is one. What they wrote stays out of both.
func (h *Handler) tellTeam(ctx context.Context) {
	rows, err := h.pool.Query(ctx, `SELECT id::text FROM users WHERE role = 'admin'`)
	if err == nil {
		var admins []string
		if admins, err = pgx.CollectRows(rows, pgx.RowTo[string]); err == nil {
			for _, id := range admins {
				h.notify.Send(id, "support.waiting", map[string]string{})
			}
		}
	}
	if err != nil {
		slog.Error("support: admins not told", "err", err)
	}
	if h.email == "" {
		return
	}
	go func() {
		ctx, cancel := context.WithTimeout(context.WithoutCancel(ctx), 30*time.Second)
		defer cancel()
		if err := h.mail.Send(ctx, h.email, "Someone wrote to support", "There is a new message in Transporter. Open Support in the admin to read and answer it."); err != nil {
			slog.Error("support: email not sent", "err", err)
		}
	}()
}

func body(r *http.Request) (int64, string, error) {
	id, err := caseID(r)
	if err != nil {
		return 0, "", err
	}
	var in struct {
		Text string `json:"text"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return 0, "", err
	}
	text, err := clean(in.Text)
	return id, text, err
}

func (h *Handler) write(w http.ResponseWriter, r *http.Request) error {
	id, text, err := body(r)
	if err != nil {
		return err
	}
	user := httpx.Caller(r.Context()).UserID
	if err := h.notTooMany(r.Context(), user); err != nil {
		return err
	}
	// Several messages in a row are one thing to answer.
	var answered bool
	err = h.pool.QueryRow(r.Context(), `SELECT m.from_us OR c.status = 'closed' FROM support_cases c JOIN support_messages m ON m.case_id = c.id
		WHERE c.id = $1 AND c.user_id = $2 ORDER BY m.id DESC LIMIT 1`, id, user).Scan(&answered)
	if errors.Is(err, pgx.ErrNoRows) {
		return httpx.NotFound("case not found")
	}
	if err != nil {
		return err
	}
	if _, err := h.add(r.Context(), id, user, user, text, false); err != nil {
		return err
	}
	if answered {
		h.tellTeam(r.Context())
	}
	return h.show(w, r, http.StatusOK, id, user)
}

func (h *Handler) answer(w http.ResponseWriter, r *http.Request) error {
	id, text, err := body(r)
	if err != nil {
		return err
	}
	user, err := h.add(r.Context(), id, httpx.Caller(r.Context()).UserID, "", text, true)
	if err != nil {
		return err
	}
	h.notify.Send(user, "support.replied", map[string]string{})
	return h.show(w, r, http.StatusOK, id, "")
}

func (h *Handler) close(w http.ResponseWriter, r *http.Request) error {
	id, err := caseID(r)
	if err != nil {
		return err
	}
	tag, err := h.pool.Exec(r.Context(), `UPDATE support_cases SET status = 'closed' WHERE id = $1`, id)
	if err != nil {
		return err
	}
	if tag.RowsAffected() == 0 {
		return httpx.NotFound("case not found")
	}
	w.WriteHeader(http.StatusNoContent)
	return nil
}
