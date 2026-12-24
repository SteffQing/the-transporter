// Package httpx holds small HTTP helpers shared by every feature package:
// JSON responses, typed errors, request decoding and the caller's identity.
package httpx

import (
	"context"
	"encoding/json"
	"errors"
	"log/slog"
	"net/http"
)

// Error is an error that maps to an HTTP response. Services return these for
// anything the client should see; any other error becomes a 500.
type Error struct {
	Status  int    `json:"-"`
	Code    string `json:"code"`
	Message string `json:"message"`
}

func (e *Error) Error() string { return e.Message }

func BadRequest(msg string) *Error   { return &Error{http.StatusBadRequest, "bad_request", msg} }
func Unauthorized(msg string) *Error { return &Error{http.StatusUnauthorized, "unauthorized", msg} }
func Forbidden(msg string) *Error    { return &Error{http.StatusForbidden, "forbidden", msg} }
func NotFound(msg string) *Error     { return &Error{http.StatusNotFound, "not_found", msg} }
func Conflict(msg string) *Error     { return &Error{http.StatusConflict, "conflict", msg} }
func TooMany(msg string) *Error      { return &Error{http.StatusTooManyRequests, "rate_limited", msg} }

// Handler is an http.HandlerFunc that returns an error instead of writing it.
type Handler func(w http.ResponseWriter, r *http.Request) error

func (h Handler) ServeHTTP(w http.ResponseWriter, r *http.Request) {
	if err := h(w, r); err != nil {
		Fail(w, r, err)
	}
}

func JSON(w http.ResponseWriter, status int, v any) error {
	w.Header().Set("Content-Type", "application/json")
	w.WriteHeader(status)
	if v == nil {
		return nil
	}
	return json.NewEncoder(w).Encode(v)
}

// ReportError is called for every unexpected (500) error. main wires it to
// Sentry; it stays a plain hook so this package doesn't depend on a vendor.
var ReportError = func(r *http.Request, err error) {}

func Fail(w http.ResponseWriter, r *http.Request, err error) {
	var he *Error
	if errors.As(err, &he) {
		_ = JSON(w, he.Status, map[string]any{"error": he})
		return
	}
	slog.Error("request failed", "method", r.Method, "path", r.URL.Path, "err", err)
	ReportError(r, err)
	_ = JSON(w, http.StatusInternalServerError, map[string]any{
		"error": &Error{Code: "internal", Message: "something went wrong"},
	})
}

// Decode reads a JSON body (max 1MB) into v, rejecting unknown fields.
func Decode(r *http.Request, v any) error {
	dec := json.NewDecoder(http.MaxBytesReader(nil, r.Body, 1<<20))
	dec.DisallowUnknownFields()
	if err := dec.Decode(v); err != nil {
		return BadRequest("invalid JSON body: " + err.Error())
	}
	return nil
}

// ---------- identity ----------

type Identity struct {
	UserID string
	// Role is the app role, rider or driver, from the access token.
	Role string
	// AdminRole is the admin site title, "admin" or "super_admin", or "" for
	// everyone else. It is only filled in by the Admin and SuperAdmin guards,
	// which read it from the database. It is separate from Role on purpose: an
	// admin can also be a driver.
	AdminRole string
}

// Titles that may use the admin site (users.admin_role). Super admins also
// handle money, full account numbers and who the admins are.
const (
	RoleAdmin      = "admin"
	RoleSuperAdmin = "super_admin"
)

// IsAdmin is true for both kinds of admin. It needs AdminRole, so it only works
// behind the Admin and SuperAdmin guards.
func (id Identity) IsAdmin() bool { return id.AdminRole == RoleAdmin || id.AdminRole == RoleSuperAdmin }

func (id Identity) IsSuperAdmin() bool { return id.AdminRole == RoleSuperAdmin }

type ctxKey struct{}

func WithIdentity(ctx context.Context, id Identity) context.Context {
	return context.WithValue(ctx, ctxKey{}, id)
}

// Caller returns the authenticated user. Only call it behind auth middleware.
func Caller(ctx context.Context) Identity {
	id, _ := ctx.Value(ctxKey{}).(Identity)
	return id
}

// Guards are the auth middlewares handed to each feature's Routes method.
type Guards struct {
	User   func(http.Handler) http.Handler // any signed-in user
	Driver func(http.Handler) http.Handler
	// These two read the caller's admin title from the database on every request, so
	// taking a title away works at once and not when the token runs out.
	Admin      func(http.Handler) http.Handler // admins and super admins
	SuperAdmin func(http.Handler) http.Handler
}
