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

// RequireNow is Require with the role the caller has in the database right
// now. A token carries the role from when it was issued, up to 15 minutes ago:
// too old to decide who may send money.
func (s *Service) RequireNow(roles ...string) func(http.Handler) http.Handler {
	signedIn := s.tokens.Require()
	return func(next http.Handler) http.Handler {
		return signedIn(http.HandlerFunc(func(w http.ResponseWriter, r *http.Request) {
			id := httpx.Caller(r.Context())
			role, err := s.store.userRole(r.Context(), id.UserID)
			if err != nil && !db.IsNoRows(err) {
				httpx.Fail(w, r, err)
				return
			}
			if !slices.Contains(roles, role) {
				httpx.Fail(w, r, httpx.Forbidden("not allowed for your account type"))
				return
			}
			id.Role = role
			next.ServeHTTP(w, r.WithContext(httpx.WithIdentity(r.Context(), id)))
		}))
	}
}
