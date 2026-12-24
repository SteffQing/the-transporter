package auth

import (
	"context"
	"errors"
	"time"

	"github.com/jackc/pgx/v5"
	"github.com/jackc/pgx/v5/pgxpool"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
)

var errNoPendingEmail = errors.New("no pending email change")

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

// ---------- email change ----------

type emailChange struct {
	NewEmail  string
	CodeHash  []byte
	Attempts  int
	ExpiresAt time.Time
	CreatedAt time.Time
}

// emailState returns the current email of a live account and whether another
// account already uses newEmail.
func (s *store) emailState(ctx context.Context, userID, newEmail string) (current string, taken bool, err error) {
	err = s.pool.QueryRow(ctx, `SELECT u.email::text, EXISTS (SELECT 1 FROM users o WHERE o.email = $2 AND o.id <> u.id)
		FROM users u WHERE u.id = $1 AND u.deleted_at IS NULL`, userID, newEmail).Scan(&current, &taken)
	return
}

func (s *store) pendingEmail(ctx context.Context, userID string) (emailChange, error) {
	var c emailChange
	err := s.pool.QueryRow(ctx, `SELECT new_email::text, code_hash, attempts, expires_at, created_at
		FROM email_changes WHERE user_id = $1`, userID).
		Scan(&c.NewEmail, &c.CodeHash, &c.Attempts, &c.ExpiresAt, &c.CreatedAt)
	return c, err
}

// savePendingEmail replaces any earlier change this person asked for.
func (s *store) savePendingEmail(ctx context.Context, userID, newEmail string, hash []byte, expires time.Time) error {
	_, err := s.pool.Exec(ctx, `INSERT INTO email_changes (user_id, new_email, code_hash, expires_at) VALUES ($1, $2, $3, $4)
		ON CONFLICT (user_id) DO UPDATE SET new_email = EXCLUDED.new_email, code_hash = EXCLUDED.code_hash,
			attempts = 0, expires_at = EXCLUDED.expires_at, created_at = now()`, userID, newEmail, hash, expires)
	return err
}

func (s *store) deletePendingEmail(ctx context.Context, userID string, hash []byte) error {
	_, err := s.pool.Exec(ctx, `DELETE FROM email_changes WHERE user_id = $1 AND code_hash = $2`, userID, hash)
	return err
}

func (s *store) bumpEmailAttempts(ctx context.Context, userID string, hash []byte) error {
	_, err := s.pool.Exec(ctx, `UPDATE email_changes SET attempts = attempts + 1 WHERE user_id = $1 AND code_hash = $2`, userID, hash)
	return err
}

// applyEmailChange moves the account to the new email and drops the pending
// row, in one transaction. It returns the old email. The row must still be the
// one the code was checked against, so two confirms can't both win.
func (s *store) applyEmailChange(ctx context.Context, userID, newEmail string, hash []byte) (old string, err error) {
	err = db.InTx(ctx, s.pool, func(tx pgx.Tx) error {
		if err := tx.QueryRow(ctx, `SELECT email::text FROM users WHERE id = $1 AND deleted_at IS NULL FOR UPDATE`, userID).Scan(&old); err != nil {
			return err
		}
		tag, err := tx.Exec(ctx, `DELETE FROM email_changes WHERE user_id = $1 AND code_hash = $2`, userID, hash)
		if err != nil {
			return err
		}
		if tag.RowsAffected() == 0 {
			return errNoPendingEmail
		}
		_, err = tx.Exec(ctx, `UPDATE users SET email = $2 WHERE id = $1`, userID, newEmail)
		return err
	})
	return
}

// adminRole is the admin site title, or nil when the user has none.
func (s *store) adminRole(ctx context.Context, userID string) (*string, error) {
	var title *string
	err := s.pool.QueryRow(ctx, `SELECT admin_role FROM users WHERE id = $1 AND deleted_at IS NULL`, userID).Scan(&title)
	return title, err
}
