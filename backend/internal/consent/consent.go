// Package consent records what each person agreed to and serves the
// documents they agreed to. Under the NDPA we must be able to prove consent,
// so acceptances and withdrawals are stored with time, IP and device.
package consent

import (
	"context"
	_ "embed"
	"net"
	"net/http"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// Documents a person can accept. Bump a version when its text changes:
// everyone is asked to accept again.
const (
	PrivacyNotice = "privacy_notice"
	IdentityCheck = "identity_check"
)

//go:embed privacy-notice.md
var privacyNotice string

var current = map[string]Document{
	PrivacyNotice: {Document: PrivacyNotice, Version: "2026-11-14", Title: "Privacy notice", Text: privacyNotice},
	IdentityCheck: {
		Document: IdentityCheck, Version: "2026-11-14", Title: "Identity check",
		Text: "To keep everyone safe, we check the identity of every passenger and driver. " +
			"You'll give your NIN, take a selfie and do a short liveness check, either on our identity verification partner's secure page " +
			"or by uploading your NIN slip for our team to review. Either way it's checked against NIMC's records. " +
			"With our partner, we receive only the result, not your NIN or selfie. If our team reviews it, we delete the photos " +
			"once the check is done and keep your NIN, encrypted, so one NIN can't be used for several accounts. " +
			"You can withdraw this consent at any time in your account, but you won't be able to book or publish trips without a verified identity.",
	},
}

type Document struct {
	Document string `json:"document"`
	Version  string `json:"version"`
	Title    string `json:"title"`
	Text     string `json:"text"` // Markdown
}

type Record struct {
	Document    string     `json:"document"`
	Version     string     `json:"version"`
	Current     bool       `json:"current"` // accepted the latest version and not withdrawn
	AcceptedAt  time.Time  `json:"accepted_at"`
	WithdrawnAt *time.Time `json:"withdrawn_at"`
}

type Service struct{ pool *pgxpool.Pool }

func NewService(pool *pgxpool.Pool) *Service { return &Service{pool} }

// CurrentVersion is the version of a document people are asked to accept today.
func CurrentVersion(doc string) string { return current[doc].Version }

// Has reports whether the user accepted the current version and hasn't withdrawn.
func (s *Service) Has(ctx context.Context, userID, doc string) (bool, error) {
	var ok bool
	err := s.pool.QueryRow(ctx, `SELECT EXISTS (SELECT 1 FROM consents
		WHERE user_id = $1 AND document = $2 AND version = $3 AND withdrawn_at IS NULL)`,
		userID, doc, current[doc].Version).Scan(&ok)
	return ok, err
}

// Require returns a 403 naming the document if the user hasn't accepted it.
func (s *Service) Require(ctx context.Context, userID, doc string) error {
	ok, err := s.Has(ctx, userID, doc)
	if err != nil {
		return err
	}
	if !ok {
		return &httpx.Error{Status: http.StatusForbidden, Code: "consent_required:" + doc, Message: "please review and accept the " + current[doc].Title + " first"}
	}
	return nil
}

func (s *Service) list(ctx context.Context, userID string) ([]Record, error) {
	rows, err := s.pool.Query(ctx, `SELECT DISTINCT ON (document) document, version, accepted_at, withdrawn_at
		FROM consents WHERE user_id = $1 ORDER BY document, accepted_at DESC`, userID)
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (Record, error) {
		var r Record
		err := row.Scan(&r.Document, &r.Version, &r.AcceptedAt, &r.WithdrawnAt)
		r.Current = r.WithdrawnAt == nil && r.Version == current[r.Document].Version
		return r, err
	})
}

// ---------- HTTP ----------

type Handler struct{ svc *Service }

func NewHandler(svc *Service) *Handler { return &Handler{svc} }

func (h *Handler) Routes(mux *http.ServeMux, g httpx.Guards) {
	mux.Handle("GET /v1/legal/{document}", httpx.Handler(h.document))
	mux.Handle("GET /v1/me/consents", g.User(httpx.Handler(h.mine)))
	mux.Handle("POST /v1/me/consents", g.User(httpx.Handler(h.accept)))
	mux.Handle("POST /v1/me/consents/{document}/withdraw", g.User(httpx.Handler(h.withdraw)))
}

func (h *Handler) document(w http.ResponseWriter, r *http.Request) error {
	doc, ok := current[r.PathValue("document")]
	if !ok {
		return httpx.NotFound("no such document")
	}
	return httpx.JSON(w, http.StatusOK, doc)
}

func (h *Handler) mine(w http.ResponseWriter, r *http.Request) error {
	rs, err := h.svc.list(r.Context(), httpx.Caller(r.Context()).UserID)
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]any{"consents": rs})
}

func (h *Handler) accept(w http.ResponseWriter, r *http.Request) error {
	var in struct {
		Document string `json:"document"`
		Version  string `json:"version"`
	}
	if err := httpx.Decode(r, &in); err != nil {
		return err
	}
	doc, ok := current[in.Document]
	if !ok {
		return httpx.BadRequest("unknown document")
	}
	// The app must send the version it showed, so we know exactly what was accepted.
	if in.Version != doc.Version {
		return httpx.Conflict("this document has been updated; please review the latest version")
	}
	ip, _, _ := net.SplitHostPort(r.RemoteAddr)
	if fwd := r.Header.Get("X-Forwarded-For"); fwd != "" {
		ip = fwd // set by Caddy
	}
	_, err := h.svc.pool.Exec(r.Context(), `INSERT INTO consents (user_id, document, version, ip, user_agent) VALUES ($1, $2, $3, $4, $5)`,
		httpx.Caller(r.Context()).UserID, doc.Document, doc.Version, ip, r.UserAgent())
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusCreated, map[string]string{"status": "accepted"})
}

func (h *Handler) withdraw(w http.ResponseWriter, r *http.Request) error {
	_, err := h.svc.pool.Exec(r.Context(), `UPDATE consents SET withdrawn_at = now()
		WHERE user_id = $1 AND document = $2 AND withdrawn_at IS NULL`, httpx.Caller(r.Context()).UserID, r.PathValue("document"))
	if err != nil {
		return err
	}
	return httpx.JSON(w, http.StatusOK, map[string]string{"status": "withdrawn"})
}
