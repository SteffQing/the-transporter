// Package users serves the signed-in user's own profile.
package users

import (
	"context"
	"net/http"
	"strings"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/files"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

type User struct {
	ID       string  `json:"id"`
	Email    string  `json:"email"`
	Phone    *string `json:"phone"`
	FullName string  `json:"full_name"`
	Role     string  `json:"role"` // the app role: rider or driver
	// The admin site title, admin or super_admin. Null for everyone else. It does
	// not change what the person can do in the app.
	AdminRole    *string   `json:"admin_role"`
	DriverStatus *string   `json:"driver_status"` // pending, approved or suspended; null without a drivers row
	Photo        *string   `json:"photo"`         // GET /v1/photos/{photo}
	CreatedAt    time.Time `json:"created_at"`
}

// Small enough that handler and SQL live together; split it if it grows.
type Handler struct {
	pool   *pgxpool.Pool
	photos files.Store
	papers Papers
}

func NewHandler(pool *pgxpool.Pool, photos files.Store, papers Papers) *Handler {
	return &Handler{pool, photos, papers}
}

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	mux.Handle("GET /v1/me", g.User(httpx.Handler(h.me)))
	mux.Handle("PATCH /v1/me", g.User(httpx.Handler(h.update)))
	mux.Handle("DELETE /v1/me", g.User(httpx.Handler(h.closeAccount)))
	mux.Handle("PUT /v1/me/photo", g.User(httpx.Handler(h.setPhoto)))
	mux.Handle("DELETE /v1/me/photo", g.User(httpx.Handler(h.removePhoto)))
	mux.Handle("GET /v1/photos/{name}", g.User(httpx.Handler(h.photo)))
	mux.Handle("GET /v1/me/impact", g.User(httpx.Handler(h.impact)))
}

func (h *Handler) me(w http.ResponseWriter, r *http.Request) error {
	u, err := h.get(r.Context(), httpx.Caller(r.Context()).UserID)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, u)
}

// An average petrol car, from the UK government's 2024 conversion factors. There
// is no Nigerian figure we trust, and older cars here likely emit more.
const co2GramsPerKm = 165

// impact estimates the CO2 kept out of the air by sharing. Each booking counts
// as one car left at home for the distance ridden, however many seats it had.
func (h *Handler) impact(w http.ResponseWriter, r *http.Request) error {
	var rides int
	var metres int64
	if err := h.pool.QueryRow(r.Context(), `SELECT count(*), COALESCE(SUM(b.alight_m - b.board_m), 0)
		FROM bookings b JOIN trips t ON t.id = b.trip_id
		WHERE b.status = 'completed' AND (b.passenger_id = $1 OR t.driver_id = $1)`,
		httpx.Caller(r.Context()).UserID).Scan(&rides, &metres); err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{
		"shared_rides": rides, "shared_km": metres / 1000, "co2_saved_grams": metres * co2GramsPerKm / 1000,
	})
}

func (h *Handler) update(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		FullName *string `json:"full_name"`
		Phone    *string `json:"phone"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	if in.FullName != nil {
		name := strings.TrimSpace(*in.FullName)
		if len(name) < 2 || len(name) > 80 {
			return httpx.BadRequest("full_name must be 2 to 80 characters")
		}
		in.FullName = &name
	}
	if in.Phone != nil && !validNigerianPhone(*in.Phone) {
		return httpx.BadRequest("phone must look like +2348012345678")
	}
	id := httpx.Caller(r.Context()).UserID
	if in.FullName != nil {
		// The name was matched to an ID, and payouts only go to an account in it.
		var locked bool
		if err := h.pool.QueryRow(r.Context(), `SELECT id_verified_at IS NOT NULL AND full_name <> $2 FROM users WHERE id = $1`, id, *in.FullName).Scan(&locked); err != nil {
			return err
		}
		if locked {
			return httpx.Conflict("your name was checked against your ID, so it can't be changed here")
		}
	}
	_, err := h.pool.Exec(r.Context(), `
		UPDATE users SET
			full_name = COALESCE($2, full_name),
			phone     = COALESCE($3, phone)
		WHERE id = $1`, id, in.FullName, in.Phone)
	if db.IsUniqueViolation(err) {
		return httpx.Conflict("that phone number is already in use")
	}
	if err != nil {
		return err
	}
	u, err := h.get(r.Context(), id)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, u)
}

func (h *Handler) get(ctx context.Context, id string) (User, error) {
	var u User
	err := h.pool.QueryRow(ctx,
		`SELECT u.id, u.email, u.phone, u.full_name, u.role, u.admin_role, d.status, u.photo, u.created_at
		FROM users u LEFT JOIN drivers d ON d.user_id = u.id WHERE u.id = $1`, id).
		Scan(&u.ID, &u.Email, &u.Phone, &u.FullName, &u.Role, &u.AdminRole, &u.DriverStatus, &u.Photo, &u.CreatedAt)
	if db.IsNoRows(err) {
		return u, httpx.NotFound("user not found")
	}
	return u, err
}

func validNigerianPhone(p string) bool {
	if len(p) != 14 || !strings.HasPrefix(p, "+234") {
		return false
	}
	for _, c := range p[1:] {
		if c < '0' || c > '9' {
			return false
		}
	}
	return true
}
