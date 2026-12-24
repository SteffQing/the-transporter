package auth

import (
	"net/http"
	"slices"
	"strings"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// Require rejects requests without a valid access token. If roles are given,
// the caller must have one of them.
func (t *Tokens) Require(roles ...string) func(http.Handler) http.Handler {
	return func(next http.Handler) http.Handler {
		return http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			raw := strings.TrimPrefix(r.Header.Get("Authorization"), "Bearer ")
			if raw == "" {
				// Browsers can't set headers on WebSocket requests.
				raw = r.URL.Query().Get("token")
			}
			userID, role, err := t.ParseAccess(raw)
			if err != nil {
				httpx.Fail(w, r, httpx.Unauthorized("missing or invalid token"))
				return
			}
			if len(roles) > 0 && !slices.Contains(roles, role) {
				httpx.Fail(w, r, httpx.Forbidden("not allowed for your account type"))
				return
			}
			ctx := httpx.WithIdentity(r.Context(), httpx.Identity{UserID: userID, Role: role})
			next.ServeHTTP(w, r.WithContext(ctx))
		})
	}
}

// RequireAdmin lets through callers whose admin title (users.admin_role) is one
// of titles. The title is read from the database on every request: it is not in
// the token, and taking it away must work at once. Identity.AdminRole is set
// for the handler; Identity.Role is the app role (rider or driver).
func (s *Service) RequireAdmin(titles ...string) func(http.Handler) http.Handler {
	signedIn := s.tokens.Require()
	return func(next http.Handler) http.Handler {
		return signedIn(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			id := httpx.Caller(r.Context())
			title, err := s.store.adminRole(r.Context(), id.UserID)
			if err != nil && !db.IsNoRows(err) {
				httpx.Fail(w, r, err)
				return
			}
			if title == nil || !slices.Contains(titles, *title) {
				httpx.Fail(w, r, httpx.Forbidden("not allowed for your account type"))
				return
			}
			id.AdminRole = *title
			next.ServeHTTP(w, r.WithContext(httpx.WithIdentity(r.Context(), id)))
		}))
	}
}
