// Package mail sends transactional email (OTP codes for now).
package mail

import (
	"bytes"
	"context"
	"encoding/json"
	"fmt"
	"io"
	"log/slog"
	"net/http"
	"strings"
	"time"
)

type Sender interface {
	Send(ctx context.Context, to, subject, body string) error
}

// LogSender prints emails to the log. Use it in development.
type LogSender struct{}

func (LogSender) Send(_ context.Context, to, subject, body string) error {
	slog.Info("email (log driver)", "to", to, "subject", subject, "body", body)
	return nil
}

// ResendSender sends through Resend's HTTP API (POST /emails). MAIL_DRIVER=resend.
type ResendSender struct {
	APIKey  string
	From    string
	BaseURL string // default https://api.resend.com
	Client  *http.Client
}

const resendDefaultBaseURL = "https://api.resend.com"

func (s ResendSender) Send(ctx context.Context, to, subject, body string) error {
	base := strings.TrimRight(s.BaseURL, "/")
	if base == "" {
		base = resendDefaultBaseURL
	}
	payload, err := json.Marshal(map[string]any{
		"from":    s.From,
		"to":      []string{to},
		"subject": subject,
		"text":    body,
	})
	if err != nil {
		return err
	}
	req, err := http.NewRequestWithContext(ctx, http.MethodPost, base+"/emails", bytes.NewReader(payload))
	if err != nil {
		return err
	}
	req.Header.Set("Authorization", "Bearer "+s.APIKey)
	req.Header.Set("Content-Type", "application/json")
	c := s.Client
	if c == nil {
		c = &http.Client{Timeout: 15 * time.Second}
	}
	res, err := c.Do(req)
	if err != nil {
		return fmt.Errorf("resend: %w", err)
	}
	defer res.Body.Close() //nolint:errcheck // response body
	if res.StatusCode >= 300 {
		raw, _ := io.ReadAll(io.LimitReader(res.Body, 4096))
		return fmt.Errorf("resend: send: HTTP %d: %s", res.StatusCode, strings.TrimSpace(string(raw)))
	}
	_, _ = io.Copy(io.Discard, io.LimitReader(res.Body, 4096))
	return nil
}
