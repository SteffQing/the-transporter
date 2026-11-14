// Package mail sends transactional email (OTP codes for now).
package mail

import (
	"context"
	"fmt"
	"log/slog"
	"net/smtp"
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

// SMTPSender works with any SMTP relay (Resend, Amazon SES, Brevo, ...).
type SMTPSender struct {
	Host, User, Pass, From string
	Port                   int
}

func (s SMTPSender) Send(_ context.Context, to, subject, body string) error {
	addr := fmt.Sprintf("%s:%d", s.Host, s.Port)
	msg := fmt.Sprintf("From: %s\r\nTo: %s\r\nSubject: %s\r\nContent-Type: text/plain; charset=UTF-8\r\n\r\n%s",
		s.From, to, subject, body)
	auth := smtp.PlainAuth("", s.User, s.Pass, s.Host)
	return smtp.SendMail(addr, auth, s.From, []string{to}, []byte(msg))
}
