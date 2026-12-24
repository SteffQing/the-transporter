// Package auth handles sign-in: email OTP today, passkeys next.
package auth

import (
	"context"
	"crypto/hmac"
	"crypto/rand"
	"crypto/sha256"
	"fmt"
	"log/slog"
	"math/big"
	"net/http"
	"net/mail"
	"strings"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	mailer "github.com/steffqing/the-transporter/backend/internal/platform/mail"
)

const otpResendGap = 60 * time.Second

type Config struct {
	Secret      string
	OTPTTL      time.Duration
	MaxAttempts int
	RefreshTTL  time.Duration
}

type Service struct {
	cfg    Config
	store  *store
	tokens *Tokens
	mail   mailer.Sender
}

func NewService(cfg Config, pool *pgxpool.Pool, tokens *Tokens, m mailer.Sender) *Service {
	return &Service{cfg: cfg, store: &store{pool}, tokens: tokens, mail: m}
}

// Session is what a successful sign-in returns to the app.
type Session struct {
	AccessToken  string  `json:"access_token"`
	RefreshToken string  `json:"refresh_token"`
	UserID       string  `json:"user_id"`
	Role         string  `json:"role"`       // the app role: rider or driver
	AdminRole    *string `json:"admin_role"` // admin or super_admin; null without an admin title
}

func normalizeEmail(raw string) (string, error) {
	addr, err := mail.ParseAddress(strings.TrimSpace(raw))
	if err != nil {
		return "", httpx.BadRequest("invalid email address")
	}
	return strings.ToLower(addr.Address), nil
}

// RequestOTP emails a 6-digit code, at most once a minute per address.
func (s *Service) RequestOTP(ctx context.Context, rawEmail string) error {
	email, err := normalizeEmail(rawEmail)
	if err != nil {
		return err
	}
	last, ok, err := s.store.lastOTPSentAt(ctx, email)
	if err != nil {
		return err
	}
	if ok && time.Since(last) < otpResendGap {
		return httpx.TooMany("please wait a minute before requesting another code")
	}

	code, err := randomCode()
	if err != nil {
		return err
	}
	hash := s.hashOTP(email, code)
	if err := s.store.insertOTP(ctx, email, hash, time.Now().Add(s.cfg.OTPTTL)); err != nil {
		return err
	}
	body := fmt.Sprintf("Your sign-in code is %s. It expires in %d minutes.", code, int(s.cfg.OTPTTL.Minutes()))
	if err := s.mail.Send(ctx, email, "Your sign-in code", body); err != nil {
		slog.Error("sign-in code not sent", "err", err)
		// Nobody got this code, so it must not make them wait a minute for the next.
		if derr := s.store.deleteOTP(ctx, email, hash); derr != nil {
			slog.Error("remove unsent code", "err", derr)
		}
		return &httpx.Error{Status: http.StatusServiceUnavailable, Code: "email_not_sent", Message: "We couldn't send your code. Please try again."}
	}
	return nil
}

// VerifyOTP checks the code and signs the user in, creating the account if new.
func (s *Service) VerifyOTP(ctx context.Context, rawEmail, code string) (Session, error) {
	email, err := normalizeEmail(rawEmail)
	if err != nil {
		return Session{}, err
	}
	invalid := httpx.Unauthorized("invalid or expired code")

	otp, err := s.store.activeOTP(ctx, email)
	if db.IsNoRows(err) {
		return Session{}, invalid
	}
	if err != nil {
		return Session{}, err
	}
	if otp.Attempts >= s.cfg.MaxAttempts {
		return Session{}, httpx.TooMany("too many attempts, request a new code")
	}
	if !hmac.Equal(otp.CodeHash, s.hashOTP(email, strings.TrimSpace(code))) {
		if err := s.store.bumpOTPAttempts(ctx, otp.ID); err != nil {
			return Session{}, err
		}
		return Session{}, invalid
	}
	if err := s.store.consumeOTP(ctx, otp.ID); err != nil {
		return Session{}, err
	}

	userID, role, err := s.store.upsertUser(ctx, email)
	if err != nil {
		return Session{}, err
	}
	return s.newSession(ctx, userID, role)
}

// Refresh rotates a refresh token: the old one is revoked, a new pair issued.
func (s *Service) Refresh(ctx context.Context, refreshToken string) (Session, error) {
	userID, err := s.store.revokeRefresh(ctx, hashToken(refreshToken))
	if db.IsNoRows(err) {
		return Session{}, httpx.Unauthorized("invalid refresh token")
	}
	if err != nil {
		return Session{}, err
	}
	// Re-read the role so promotions (rider -> driver) apply on refresh.
	role, err := s.store.userRole(ctx, userID)
	if err != nil {
		return Session{}, err
	}
	return s.newSession(ctx, userID, role)
}

func (s *Service) Logout(ctx context.Context, refreshToken string) error {
	_, err := s.store.revokeRefresh(ctx, hashToken(refreshToken))
	if db.IsNoRows(err) {
		return nil
	}
	return err
}

func (s *Service) newSession(ctx context.Context, userID, role string) (Session, error) {
	access, err := s.tokens.IssueAccess(userID, role)
	if err != nil {
		return Session{}, err
	}
	raw, hash := newRefreshToken()
	if err := s.store.insertRefresh(ctx, userID, hash, time.Now().Add(s.cfg.RefreshTTL)); err != nil {
		return Session{}, err
	}
	adminRole, err := s.store.adminRole(ctx, userID)
	if err != nil {
		return Session{}, err
	}
	return Session{AccessToken: access, RefreshToken: raw, UserID: userID, Role: role, AdminRole: adminRole}, nil
}

// hashOTP keys the hash with the server secret so a leaked table can't be
// brute-forced offline.
func (s *Service) hashOTP(email, code string) []byte {
	m := hmac.New(sha256.New, []byte(s.cfg.Secret))
	m.Write([]byte(email + ":" + code))
	return m.Sum(nil)
}

func randomCode() (string, error) {
	n, err := rand.Int(rand.Reader, big.NewInt(1_000_000))
	if err != nil {
		return "", err
	}
	return fmt.Sprintf("%06d", n.Int64()), nil
}
