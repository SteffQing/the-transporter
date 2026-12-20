package auth

import (
	"context"
	"crypto/rand"
	"encoding/base64"
	"encoding/json"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"sync"
	"time"

	"github.com/go-webauthn/webauthn/protocol"
	"github.com/go-webauthn/webauthn/webauthn"
	"github.com/jackc/pgx/v5"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// Passkeys (WebAuthn) are the main sign-in. Flow:
//
//	register: signed-in user -> BeginRegister -> device creates key -> FinishRegister
//	login:    BeginLogin (no email needed) -> device signs -> FinishLogin -> Session
//
// Email OTP stays for first sign-up and account recovery.

type PasskeyConfig struct {
	RPID          string // your domain, e.g. "yourdomain.ng" (or "localhost" in dev)
	RPDisplayName string
	// Allowed origins: the web app/admin URLs plus each Android app's
	// "android:apk-key-hash:<base64url sha256 of signing cert>".
	Origins []string
}

type Passkeys struct {
	wa       *webauthn.WebAuthn
	svc      *Service
	sessions *ceremonies
}

func NewPasskeys(cfg PasskeyConfig, svc *Service) (*Passkeys, error) {
	wa, err := webauthn.New(&webauthn.Config{
		RPID:          cfg.RPID,
		RPDisplayName: cfg.RPDisplayName,
		RPOrigins:     cfg.Origins,
	})
	if err != nil {
		return nil, fmt.Errorf("webauthn config: %w", err)
	}
	return &Passkeys{wa: wa, svc: svc, sessions: newCeremonies()}, nil
}

// PasskeyInfo is what the user sees in their list of passkeys.
type PasskeyInfo struct {
	ID         int64      `json:"id"`
	Name       string     `json:"name"`
	CreatedAt  time.Time  `json:"created_at"`
	LastUsedAt *time.Time `json:"last_used_at"`
}

// BeginRegister returns options for navigator.credentials.create / Android
// CreatePublicKeyCredentialRequest.
func (p *Passkeys) BeginRegister(ctx context.Context, userID string) (any, error) {
	u, err := p.loadUser(ctx, userID)
	if err != nil {
		return nil, err
	}
	options, session, err := p.wa.BeginRegistration(u,
		webauthn.WithResidentKeyRequirement(protocol.ResidentKeyRequirementRequired), // discoverable: no email at login
		webauthn.WithExclusions(u.descriptors()),                                     // don't register the same device twice
	)
	if err != nil {
		slog.Error("passkey register begin failed", "user", userID, "err", err)
		return nil, &httpx.Error{Status: http.StatusInternalServerError, Code: "passkeys_unavailable",
			Message: "passkeys aren't available right now, use your email code"}
	}
	p.sessions.put("reg:"+userID, *session, userID)
	return options.Response, nil
}

// FinishRegister verifies the device's response and saves the passkey.
func (p *Passkeys) FinishRegister(ctx context.Context, userID, name string, body io.Reader) (PasskeyInfo, error) {
	session, _, ok := p.sessions.take("reg:" + userID)
	if !ok {
		return PasskeyInfo{}, httpx.BadRequest("registration expired, start again")
	}
	parsed, err := protocol.ParseCredentialCreationResponseBody(body)
	if err != nil {
		return PasskeyInfo{}, httpx.BadRequest("invalid passkey response")
	}
	u, err := p.loadUser(ctx, userID)
	if err != nil {
		return PasskeyInfo{}, err
	}
	cred, err := p.wa.CreateCredential(u, session, parsed)
	if err != nil {
		// The library error is technical (origin/RP/attestation detail); log it and tell
		// the person what they can do instead of showing it in the app.
		slog.Warn("passkey register verify failed", "user", userID, "err", err)
		return PasskeyInfo{}, httpx.BadRequest("couldn't verify that passkey, please try again")
	}
	if name == "" {
		name = "Passkey"
	}
	return p.svc.store.insertPasskey(ctx, userID, name, cred)
}

// BeginLogin starts a usernameless login. The returned ceremony id must be
// sent back with FinishLogin.
func (p *Passkeys) BeginLogin() (ceremonyID string, options any, err error) {
	assertion, session, err := p.wa.BeginDiscoverableLogin()
	if err != nil {
		slog.Error("passkey login begin failed", "err", err)
		return "", nil, &httpx.Error{Status: http.StatusInternalServerError, Code: "passkeys_unavailable",
			Message: "passkeys aren't available right now, use your email code"}
	}
	ceremonyID = randomID()
	p.sessions.put("login:"+ceremonyID, *session, "")
	return ceremonyID, assertion.Response, nil
}

func (p *Passkeys) FinishLogin(ctx context.Context, ceremonyID string, body io.Reader) (Session, error) {
	session, _, ok := p.sessions.take("login:" + ceremonyID)
	if !ok {
		return Session{}, httpx.BadRequest("sign-in expired, try again")
	}
	parsed, err := protocol.ParseCredentialRequestResponseBody(body)
	if err != nil {
		return Session{}, httpx.BadRequest("invalid passkey response")
	}

	var owner *passkeyUser
	cred, err := p.wa.ValidateDiscoverableLogin(func(rawID, userHandle []byte) (webauthn.User, error) {
		u, err := p.loadUser(ctx, string(userHandle))
		owner = u
		return u, err
	}, session, parsed)
	if err != nil || owner == nil {
		slog.Warn("passkey login verify failed", "err", err)
		return Session{}, httpx.Unauthorized("passkey not recognised")
	}
	if err := p.svc.store.touchPasskey(ctx, cred); err != nil {
		return Session{}, err
	}
	return p.svc.newSession(ctx, owner.id, owner.role)
}

func (p *Passkeys) List(ctx context.Context, userID string) ([]PasskeyInfo, error) {
	return p.svc.store.listPasskeys(ctx, userID)
}

func (p *Passkeys) Delete(ctx context.Context, userID string, id int64) error {
	return p.svc.store.deletePasskey(ctx, userID, id)
}

// ---------- webauthn.User ----------

type passkeyUser struct {
	id, email, name, role string
	creds                 []webauthn.Credential
}

func (u *passkeyUser) WebAuthnID() []byte                         { return []byte(u.id) }
func (u *passkeyUser) WebAuthnName() string                       { return u.email }
func (u *passkeyUser) WebAuthnDisplayName() string                { return firstNonEmpty(u.name, u.email) }
func (u *passkeyUser) WebAuthnCredentials() []webauthn.Credential { return u.creds }

func (u *passkeyUser) descriptors() []protocol.CredentialDescriptor {
	out := make([]protocol.CredentialDescriptor, 0, len(u.creds))
	for _, c := range u.creds {
		out = append(out, c.Descriptor())
	}
	return out
}

func (p *Passkeys) loadUser(ctx context.Context, userID string) (*passkeyUser, error) {
	u, err := p.svc.store.passkeyUser(ctx, userID)
	if db.IsNoRows(err) {
		return nil, httpx.NotFound("user not found")
	}
	return u, err
}

// ---------- store ----------

func (s *store) passkeyUser(ctx context.Context, userID string) (*passkeyUser, error) {
	u := &passkeyUser{}
	err := s.pool.QueryRow(ctx, `SELECT id, email, full_name, role FROM users WHERE id::text = $1`, userID).
		Scan(&u.id, &u.email, &u.name, &u.role)
	if err != nil {
		return nil, err
	}
	rows, err := s.pool.Query(ctx, `SELECT credential FROM passkeys WHERE user_id = $1`, u.id)
	if err != nil {
		return nil, err
	}
	u.creds, err = pgx.CollectRows(rows, func(row pgx.CollectableRow) (webauthn.Credential, error) {
		var raw []byte
		var c webauthn.Credential
		if err := row.Scan(&raw); err != nil {
			return c, err
		}
		return c, json.Unmarshal(raw, &c)
	})
	return u, err
}

func (s *store) insertPasskey(ctx context.Context, userID, name string, c *webauthn.Credential) (PasskeyInfo, error) {
	raw, err := json.Marshal(c)
	if err != nil {
		return PasskeyInfo{}, err
	}
	info := PasskeyInfo{Name: name}
	err = s.pool.QueryRow(ctx, `
		INSERT INTO passkeys (user_id, credential_id, sign_count, transports, credential, name)
		VALUES ($1, $2, $3, $4, $5, $6) RETURNING id, created_at`,
		userID, c.ID, int64(c.Authenticator.SignCount), transports(c), raw, name).Scan(&info.ID, &info.CreatedAt)
	if db.IsUniqueViolation(err) {
		return info, httpx.Conflict("this passkey is already registered")
	}
	return info, err
}

func (s *store) touchPasskey(ctx context.Context, c *webauthn.Credential) error {
	raw, err := json.Marshal(c)
	if err != nil {
		return err
	}
	_, err = s.pool.Exec(ctx, `UPDATE passkeys SET credential = $2, sign_count = $3, last_used_at = now()
		WHERE credential_id = $1`, c.ID, raw, int64(c.Authenticator.SignCount))
	return err
}

func (s *store) listPasskeys(ctx context.Context, userID string) ([]PasskeyInfo, error) {
	rows, err := s.pool.Query(ctx, `SELECT id, name, created_at, last_used_at FROM passkeys
		WHERE user_id = $1 ORDER BY created_at`, userID)
	if err != nil {
		return nil, err
	}
	return pgx.CollectRows(rows, func(row pgx.CollectableRow) (PasskeyInfo, error) {
		var p PasskeyInfo
		err := row.Scan(&p.ID, &p.Name, &p.CreatedAt, &p.LastUsedAt)
		return p, err
	})
}

func (s *store) deletePasskey(ctx context.Context, userID string, id int64) error {
	tag, err := s.pool.Exec(ctx, `DELETE FROM passkeys WHERE id = $1 AND user_id = $2`, id, userID)
	if err == nil && tag.RowsAffected() == 0 {
		return httpx.NotFound("passkey not found")
	}
	return err
}

func transports(c *webauthn.Credential) []string {
	out := make([]string, 0, len(c.Transport))
	for _, t := range c.Transport {
		out = append(out, string(t))
	}
	return out
}

// ---------- short-lived ceremony state (in memory, single server) ----------

type ceremony struct {
	data    webauthn.SessionData
	userID  string
	expires time.Time
}

type ceremonies struct {
	mu sync.Mutex
	m  map[string]ceremony
}

func newCeremonies() *ceremonies { return &ceremonies{m: map[string]ceremony{}} }

func (c *ceremonies) put(key string, data webauthn.SessionData, userID string) {
	c.mu.Lock()
	defer c.mu.Unlock()
	now := time.Now()
	for k, v := range c.m { // tiny map; sweeping on write is enough
		if now.After(v.expires) {
			delete(c.m, k)
		}
	}
	c.m[key] = ceremony{data: data, userID: userID, expires: now.Add(5 * time.Minute)}
}

func (c *ceremonies) take(key string) (webauthn.SessionData, string, bool) {
	c.mu.Lock()
	defer c.mu.Unlock()
	v, ok := c.m[key]
	delete(c.m, key)
	if !ok || time.Now().After(v.expires) {
		return webauthn.SessionData{}, "", false
	}
	return v.data, v.userID, true
}

func randomID() string {
	b := make([]byte, 18)
	_, _ = rand.Read(b)
	return base64.RawURLEncoding.EncodeToString(b)
}

func firstNonEmpty(a, b string) string {
	if a != "" {
		return a
	}
	return b
}
