package auth

import (
	"context"
	"time"

	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
)

type store struct{ pool *pgxpool.Pool }

type otpRow struct {
	ID        int64
	CodeHash  []byte
	Attempts  int
	ExpiresAt time.Time
}

func (s *store) lastOTPSentAt(ctx context.Context, email string) (time.Time, bool, error) {
	var t time.Time
	err := s.pool.QueryRow(ctx,
		`SELECT created_at FROM otp_codes WHERE email = $1 ORDER BY created_at DESC LIMIT 1`, email).Scan(&t)
	if db.IsNoRows(err) {
		return t, false, nil
	}
	return t, err == nil, err
}

func (s *store) insertOTP(ctx context.Context, email string, hash []byte, expires time.Time) error {
	_, err := s.pool.Exec(ctx,
		`INSERT INTO otp_codes (email, code_hash, expires_at) VALUES ($1, $2, $3)`, email, hash, expires)
	return err
}

func (s *store) deleteOTP(ctx context.Context, email string, hash []byte) error {
	_, err := s.pool.Exec(ctx, `DELETE FROM otp_codes WHERE email = $1 AND code_hash = $2`, email, hash)
	return err
}

// activeOTP returns the newest unconsumed, unexpired code for the email.
func (s *store) activeOTP(ctx context.Context, email string) (otpRow, error) {
	var o otpRow
	err := s.pool.QueryRow(ctx, `
		SELECT id, code_hash, attempts, expires_at FROM otp_codes
		WHERE email = $1 AND consumed_at IS NULL AND expires_at > now()
		ORDER BY created_at DESC LIMIT 1`, email).
		Scan(&o.ID, &o.CodeHash, &o.Attempts, &o.ExpiresAt)
	return o, err
}

func (s *store) bumpOTPAttempts(ctx context.Context, id int64) error {
	_, err := s.pool.Exec(ctx, `UPDATE otp_codes SET attempts = attempts + 1 WHERE id = $1`, id)
	return err
}

func (s *store) consumeOTP(ctx context.Context, id int64) error {
	_, err := s.pool.Exec(ctx, `UPDATE otp_codes SET consumed_at = now() WHERE id = $1`, id)
	return err
}

// upsertUser returns the user for this email, creating a rider if new.
func (s *store) upsertUser(ctx context.Context, email string) (id, role string, err error) {
	err = s.pool.QueryRow(ctx, `
		INSERT INTO users (email) VALUES ($1)
		ON CONFLICT (email) DO UPDATE SET email = EXCLUDED.email
		RETURNING id, role`, email).Scan(&id, &role)
	return
}

func (s *store) userRole(ctx context.Context, userID string) (string, error) {
	var role string
	err := s.pool.QueryRow(ctx, `SELECT role FROM users WHERE id = $1`, userID).Scan(&role)
	return role, err
}

func (s *store) insertRefresh(ctx context.Context, userID string, hash []byte, expires time.Time) error {
	_, err := s.pool.Exec(ctx,
		`INSERT INTO refresh_tokens (user_id, token_hash, expires_at) VALUES ($1, $2, $3)`, userID, hash, expires)
	return err
}

// revokeRefresh revokes a live refresh token and returns its user.
func (s *store) revokeRefresh(ctx context.Context, hash []byte) (string, error) {
	var userID string
	err := s.pool.QueryRow(ctx, `
		UPDATE refresh_tokens SET revoked_at = now()
		WHERE token_hash = $1 AND revoked_at IS NULL AND expires_at > now()
		RETURNING user_id`, hash).Scan(&userID)
	return userID, err
}
