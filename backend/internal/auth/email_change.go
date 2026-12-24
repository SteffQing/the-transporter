package auth

import (
	"context"
	"crypto/hmac"
	"errors"
	"fmt"
	"log/slog"
	"net/http"
	"strings"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// Changing the sign-in email takes two steps: a code goes to the NEW address
// (RequestEmailChange), and typing it back (ConfirmEmailChange) proves the
// person can read that mailbox. The old address is told once it has changed.

var askAgain = httpx.BadRequest("that code has expired or was tried too many times. Ask for a new code")

// emailChangeHash binds the code to the person and the address it was sent to.
func (s *Service) emailChangeHash(userID, email, code string) []byte {
	return s.hashOTP("change:"+userID+":"+email, code)
}

// RequestEmailChange emails a 6-digit code to the new address, at most once a
// minute per person.
func (s *Service) RequestEmailChange(ctx context.Context, userID, rawEmail string) error {
	email, err := normalizeEmail(rawEmail)
	if err != nil {
		return err
	}
	current, taken, err := s.store.emailState(ctx, userID, email)
	if db.IsNoRows(err) {
		return httpx.Unauthorized("account not found")
	}
	if err != nil {
		return err
	}
	if strings.EqualFold(current, email) {
		return httpx.BadRequest("that is already your email")
	}
	if taken {
		return httpx.Conflict("that email is already used by another account")
	}

	pending, err := s.store.pendingEmail(ctx, userID)
	if err != nil && !db.IsNoRows(err) {
		return err
	}
	if err == nil && time.Since(pending.CreatedAt) < otpResendGap {
		return httpx.TooMany("please wait a minute before requesting another code")
	}

	code, err := randomCode()
	if err != nil {
		return err
	}
	hash := s.emailChangeHash(userID, email, code)
	if err := s.store.savePendingEmail(ctx, userID, email, hash, time.Now().Add(s.cfg.OTPTTL)); err != nil {
		return err
	}
	body := fmt.Sprintf("Your code to change your sign-in email is %s. It expires in %d minutes. If you did not ask for this, ignore this email.",
		code, int(s.cfg.OTPTTL.Minutes()))
	if err := s.mail.Send(ctx, email, "Confirm your new email", body); err != nil {
		slog.Error("email change code not sent", "err", err)
		// Nobody got this code, so it must not make them wait a minute for the next.
		if derr := s.store.deletePendingEmail(ctx, userID, hash); derr != nil {
			slog.Error("remove unsent email change", "err", derr)
		}
		return &httpx.Error{Status: http.StatusServiceUnavailable, Code: "email_not_sent", Message: "We couldn't send your code. Please try again."}
	}
	return nil
}

// ConfirmEmailChange checks the code and moves the account to the new email.
// It returns the new address.
func (s *Service) ConfirmEmailChange(ctx context.Context, userID, rawEmail, code string) (string, error) {
	email, err := normalizeEmail(rawEmail)
	if err != nil {
		return "", err
	}
	pending, err := s.store.pendingEmail(ctx, userID)
	if db.IsNoRows(err) || (err == nil && !strings.EqualFold(pending.NewEmail, email)) {
		return "", httpx.BadRequest("no email change is waiting for that address. Ask for a new code")
	}
	if err != nil {
		return "", err
	}
	if time.Now().After(pending.ExpiresAt) || pending.Attempts >= s.cfg.MaxAttempts {
		return "", askAgain
	}
	if !hmac.Equal(pending.CodeHash, s.emailChangeHash(userID, email, strings.TrimSpace(code))) {
		if err := s.store.bumpEmailAttempts(ctx, userID, pending.CodeHash); err != nil {
			return "", err
		}
		return "", httpx.BadRequest("that code is not right")
	}

	old, err := s.store.applyEmailChange(ctx, userID, email, pending.CodeHash)
	switch {
	case errors.Is(err, errNoPendingEmail):
		return "", askAgain
	case db.IsUniqueViolation(err):
		return "", httpx.Conflict("that email is already used by another account")
	case db.IsNoRows(err):
		return "", httpx.Unauthorized("account not found")
	case err != nil:
		return "", err
	}
	// The change is done; a failed notice must not undo it.
	notice := fmt.Sprintf("The sign-in email on your account was changed to %s. If this was not you, contact support right away.", email)
	if err := s.mail.Send(ctx, old, "Your sign-in email was changed", notice); err != nil {
		slog.Error("email change notice not sent", "err", err)
	}
	return email, nil
}
