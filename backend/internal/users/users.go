// Package users serves the signed-in user's own profile.
package users

import (
	"context"
	"net/http"
	"strings"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

type User struct {
	ID        string    `json:"id"`
	Email     string    `json:"email"`
	Phone     *string   `json:"phone"`
	FullName  string    `json:"full_name"`
	Role      string    `json:"role"`
	CreatedAt time.Time `json:"created_at"`
}

// Small enough that handler and SQL live together; split it if it grows.
type Handler struct{ pool *pgxpool.Pool }

func NewHandler(pool *pgxpool.Pool) *Handler { return &Handler{pool} }

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	mux.Handle("GET /v1/me", g.User(httpx.Handler(h.me)))
	mux.Handle("PATCH /v1/me", g.User(httpx.Handler(h.update)))
}

func (h *Handler) me(w http.ResponseWriter, r *http.Request) error {
	u, err := h.get(r.Context(), httpx.Caller(r.Context()).UserID)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, u)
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
		`SELECT id, email, phone, full_name, role, created_at FROM users WHERE id = $1`, id).
		Scan(&u.ID, &u.Email, &u.Phone, &u.FullName, &u.Role, &u.CreatedAt)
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
