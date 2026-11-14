// Package config loads runtime settings from environment variables.
package config

import (
	"fmt"
	"os"
	"strconv"
	"time"
)

type Config struct {
	Env         string // "dev" or "prod"
	HTTPAddr    string
	DatabaseURL string

	JWTSecret     string
	AccessTTL     time.Duration
	RefreshTTL    time.Duration
	OTPTTL        time.Duration
	OTPMaxAttempt int

	// Mail: "log" prints OTPs to stdout (dev). "smtp" is for Resend/SES SMTP.
	MailDriver string
	MailFrom   string
	SMTPHost   string
	SMTPPort   int
	SMTPUser   string
	SMTPPass   string

	// Payments: "mock" (default) or "kuda".
	PaymentProvider string
	KudaBaseURL     string
	KudaEmail       string
	KudaAPIKey      string

	// Dispatch and pricing
	MatchRadiusKm   float64
	DriverStaleTime time.Duration
	OfferTimeout    time.Duration
	BaseFareKobo    int64
	PerKmKobo       int64
	CommissionPct   int64

	// Comma-separated origins allowed to call the API from a browser
	// (admin and web app). Empty means same-origin only.
	CORSOrigins string

	// Passkeys (WebAuthn)
	PasskeyRPID    string
	PasskeyRPName  string
	PasskeyOrigins string // comma-separated

	// Error tracking. Empty DSN disables Sentry.
	SentryDSN string
	Release   string
}

func Load() (Config, error) {
	c := Config{
		Env:             get("APP_ENV", "dev"),
		HTTPAddr:        get("HTTP_ADDR", ":8080"),
		DatabaseURL:     get("DATABASE_URL", "postgres://transporter:transporter@localhost:5432/transporter?sslmode=disable"),
		JWTSecret:       get("JWT_SECRET", ""),
		AccessTTL:       dur("ACCESS_TTL", 15*time.Minute),
		RefreshTTL:      dur("REFRESH_TTL", 30*24*time.Hour),
		OTPTTL:          dur("OTP_TTL", 10*time.Minute),
		OTPMaxAttempt:   num("OTP_MAX_ATTEMPTS", 5),
		MailDriver:      get("MAIL_DRIVER", "log"),
		MailFrom:        get("MAIL_FROM", "no-reply@example.com"),
		SMTPHost:        get("SMTP_HOST", ""),
		SMTPPort:        num("SMTP_PORT", 587),
		SMTPUser:        get("SMTP_USER", ""),
		SMTPPass:        get("SMTP_PASS", ""),
		PaymentProvider: get("PAYMENT_PROVIDER", "mock"),
		KudaBaseURL:     get("KUDA_BASE_URL", "http://kuda-openapi-uat.kudabank.com/v2.1"),
		KudaEmail:       get("KUDA_EMAIL", ""),
		KudaAPIKey:      get("KUDA_API_KEY", ""),
		MatchRadiusKm:   flt("MATCH_RADIUS_KM", 5),
		DriverStaleTime: dur("DRIVER_STALE_AFTER", 2*time.Minute),
		OfferTimeout:    dur("OFFER_TIMEOUT", 20*time.Second),
		BaseFareKobo:    int64(num("BASE_FARE_KOBO", 30000)), // N300
		PerKmKobo:       int64(num("PER_KM_KOBO", 10000)),    // N100 per km
		CommissionPct:   int64(num("COMMISSION_PCT", 15)),
		CORSOrigins:     get("CORS_ORIGINS", ""),
		PasskeyRPID:     get("PASSKEY_RP_ID", "localhost"),
		PasskeyRPName:   get("PASSKEY_RP_NAME", "Transporter"),
		PasskeyOrigins:  get("PASSKEY_ORIGINS", "http://localhost:5173"),
		SentryDSN:       get("SENTRY_DSN", ""),
		Release:         get("RELEASE", "dev"),
	}
	if c.JWTSecret == "" {
		if c.Env == "prod" {
			return c, fmt.Errorf("JWT_SECRET is required in prod")
		}
		c.JWTSecret = "dev-only-insecure-secret"
	}
	return c, nil
}

func get(k, def string) string {
	if v, ok := os.LookupEnv(k); ok && v != "" {
		return v
	}
	return def
}

func num(k string, def int) int {
	if v, err := strconv.Atoi(os.Getenv(k)); err == nil {
		return v
	}
	return def
}

func flt(k string, def float64) float64 {
	if v, err := strconv.ParseFloat(os.Getenv(k), 64); err == nil {
		return v
	}
	return def
}

func dur(k string, def time.Duration) time.Duration {
	if v, err := time.ParseDuration(os.Getenv(k)); err == nil {
		return v
	}
	return def
}
