package auth

import (
	"net/http"
	"slices"
	"strings"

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
