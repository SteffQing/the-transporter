// Package config loads runtime settings from environment variables.
package config

import (
	"bufio"
	"fmt"
	"os"
	"strconv"
	"strings"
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

	// Mail: "log" prints OTPs to stdout (dev), "resend" uses Resend's HTTP API.
	MailDriver   string
	MailFrom     string
	ResendAPIKey string

	// Payments: "mock" (default) or "kuda".
	PaymentProvider string
	PaystackKey     string // real account names while payments are "mock"
	KudaBaseURL     string
	KudaEmail       string
	KudaAPIKey      string
	KudaAccount     string // business account transfers are sent from
	KudaHookUser    string // webhook username/password set in Kuda's dashboard
	KudaHookPass    string
	KudaDebug       bool // log raw Kuda responses (sandbox only)

	// Push notifications: a Firebase service account as JSON, base64 or a file path. Blank: off.
	FirebaseAccount string
	// Where the admin site lives; alert emails link to it.
	AdminURL string
	// Shown on Support in the app. Blank ones are left out.
	SupportEmail, SupportWhatsApp string

	// Trips and money
	PayWindow time.Duration // how long a passenger has to pay after approval
	// Percent of the fare a passenger who didn't show up gets back.
	NoShowRefundPct int64
	// Late cancellation rules, e.g. "24h:75,2h:50" (pricing.ParseCancelSteps).
	LateCancelRefund string
	CommissionPct    int64
	MaxKoboPerKm     int64 // cost-sharing guardrail on driver-set prices

	// Where verification uploads are stored (outside any web root)
	UploadDir string
	// Or in an S3-compatible bucket, when UploadBucket is set. The names match
	// what Neon Object Storage gives you.
	UploadBucket, S3Endpoint, S3Region, S3KeyID, S3Secret string
	// Who checks identity: "ninja" (hosted NIN + selfie + liveness) or
	// "manual" (NIN slip uploads reviewed in the admin dashboard).
	IdentityProvider string
	NinjaBaseURL     string
	NinjaSecretKey   string
	NinjaFlowID      string
	NinjaWebhookKey  string

	// 32-byte key (base64) that encrypts NINs. It also opens account numbers saved before migration 0027.
	// Generate with: openssl rand -base64 32. Losing it loses that data.
	DataKey string

	// Comma-separated origins allowed to call the API from a browser
	// (admin and web app). Empty means same-origin only.
	CORSOrigins string
	// The public page a shared trip link opens (the landing site).
	ShareURL string

	// Passkeys (WebAuthn)
	PasskeyRPID    string
	PasskeyRPName  string
	PasskeyOrigins string // comma-separated

	// Map/location provider switches. Values are independently selectable.
	PlacesProvider  string
	PlacesAPIKey    string
	RoutingProvider string
	RoutesAPIKey    string
	// Used while Google is down (and when the app asks for open results), only
	// when the provider above is google: PLACES_FALLBACK is pelias, photon or
	// none; ROUTING_FALLBACK is ors, osrm or none.
	PlacesFallback  string
	RoutingFallback string

	// Routing (driver ETA to the pickup point). ORS_API_KEY is the
	// OpenRouteService key; an empty RoutingBaseURL means the hosted ORS API.
	// Setting RoutingBaseURL points routing at the self-hosted OSRM service.
	ORSAPIKey      string
	RoutingBaseURL string
	// Overpass (OpenStreetMap) snaps coordinates to the nearest highway.
	// Empty uses the public OpenStreetMap France instance.
	OverpassURL string

	// Location search. Empty uses HeiGIT Pelias with ORS_API_KEY (plus the
	// Overpass OSM pass). Set GeocoderBaseURL to a self-hosted Photon to use
	// that instead; the public photon.komoot.io demo is ignored (it throttles
	// app traffic).
	GeocoderBaseURL string

	// Error tracking. Empty DSN disables Sentry.
	SentryDSN string
	Release   string
}

func Load() (Config, error) {
	// `go run ./cmd/api` from backend/ picks up backend/.env on any OS without
	// needing make or a shell helper. Variables already in the real environment
	// win, so production (which sets them directly) is unaffected.
	loadDotEnv(".env")

	c := Config{
		Env:              get("APP_ENV", "dev"),
		HTTPAddr:         get("HTTP_ADDR", ":8080"),
		DatabaseURL:      get("DATABASE_URL", "postgres://transporter:transporter@localhost:5432/transporter?sslmode=disable"),
		JWTSecret:        get("JWT_SECRET", ""),
		AccessTTL:        dur("ACCESS_TTL", 15*time.Minute),
		RefreshTTL:       dur("REFRESH_TTL", 30*24*time.Hour),
		OTPTTL:           dur("OTP_TTL", 10*time.Minute),
		OTPMaxAttempt:    num("OTP_MAX_ATTEMPTS", 5),
		MailDriver:       get("MAIL_DRIVER", "log"),
		MailFrom:         get("MAIL_FROM", "no-reply@example.com"),
		ResendAPIKey:     get("RESEND_API_KEY", ""),
		PaymentProvider:  get("PAYMENT_PROVIDER", "mock"),
		KudaBaseURL:      get("KUDA_BASE_URL", "https://kuda-openapi-uat.kudabank.com/v2.1"),
		KudaEmail:        get("KUDA_EMAIL", ""),
		KudaAPIKey:       get("KUDA_API_KEY", ""),
		FirebaseAccount:  get("FIREBASE_SERVICE_ACCOUNT_JSON", ""),
		AdminURL:         get("ADMIN_URL", "https://admin.transporter.robin-syndicate.xyz"),
		SupportEmail:     get("SUPPORT_EMAIL", ""),
		SupportWhatsApp:  get("SUPPORT_WHATSAPP", ""),
		PayWindow:        dur("PAY_WINDOW", 30*time.Minute),
		NoShowRefundPct:  int64(num("NO_SHOW_REFUND_PCT", 50)),
		LateCancelRefund: get("LATE_CANCEL_REFUND", ""),
		CommissionPct:    int64(num("COMMISSION_PCT", 5)),
		MaxKoboPerKm:     int64(num("MAX_KOBO_PER_KM", 15000)), // N150 per km per seat
		UploadBucket:     get("UPLOAD_BUCKET", ""), S3Endpoint: get("AWS_ENDPOINT_URL_S3", ""), S3Region: get("AWS_REGION", ""),
		S3KeyID: get("AWS_ACCESS_KEY_ID", ""), S3Secret: get("AWS_SECRET_ACCESS_KEY", ""),
		PaystackKey:      get("PAYSTACK_SECRET_KEY", ""),
		UploadDir:        get("UPLOAD_DIR", "./data/uploads"),
		IdentityProvider: get("IDENTITY_PROVIDER", "manual"),
		NinjaBaseURL:     get("NINJA_BASE_URL", "https://api.sandbox.ninja.boucloud.io"),
		NinjaSecretKey:   get("NINJA_SECRET_KEY", ""),
		NinjaFlowID:      get("NINJA_FLOW_ID", ""),
		NinjaWebhookKey:  get("NINJA_WEBHOOK_SECRET", ""),
		DataKey:          get("DATA_KEY", ""),
		CORSOrigins:      get("CORS_ORIGINS", ""),
		ShareURL:         get("SHARE_URL", "https://transporter.robin-syndicate.xyz/share"),
		PasskeyRPID:      get("PASSKEY_RP_ID", "localhost"),
		PasskeyRPName:    get("PASSKEY_RP_NAME", "Transporter"),
		PasskeyOrigins:   get("PASSKEY_ORIGINS", "http://localhost:5173"),
		PlacesProvider:   get("PLACES_PROVIDER", "pelias"),
		PlacesAPIKey:     get("GOOGLE_PLACES_API_KEY", ""),
		RoutingProvider:  get("ROUTING_PROVIDER", "ors"),
		RoutesAPIKey:     get("GOOGLE_ROUTES_API_KEY", ""),
		PlacesFallback:   get("PLACES_FALLBACK", "pelias"),
		RoutingFallback:  get("ROUTING_FALLBACK", "ors"),
		ORSAPIKey:        get("ORS_API_KEY", ""),
		RoutingBaseURL:   get("ROUTING_BASE_URL", ""),
		OverpassURL:      get("OVERPASS_URL", ""),
		GeocoderBaseURL:  get("GEOCODER_BASE_URL", ""),
		SentryDSN:        get("SENTRY_DSN", ""),
		Release:          get("RELEASE", "dev"),
	}
	if c.NoShowRefundPct < 0 || c.NoShowRefundPct > 100 {
		return c, fmt.Errorf("NO_SHOW_REFUND_PCT must be between 0 and 100")
	}
	if c.JWTSecret == "" {
		if c.Env == "prod" {
			return c, fmt.Errorf("JWT_SECRET is required in prod")
		}
		c.JWTSecret = "dev-only-insecure-secret"
	}
	if c.DataKey == "" {
		if c.Env == "prod" {
			return c, fmt.Errorf("DATA_KEY is required in prod")
		}
		c.DataKey = "ZGV2LW9ubHktaW5zZWN1cmUtZGF0YS1rZXktMzJieSE=" // 32 bytes, dev only
	}
	return c, nil
}

// loadDotEnv sets environment variables from a KEY=VALUE file for any key not
// already present in the environment. A missing file is fine (defaults apply).
// Blank lines, # comments, an optional leading "export", surrounding spaces and
// matching single or double quotes are handled. The value may contain '=' and
// '&' (base64 keys, query strings); only the first '=' splits.
func loadDotEnv(path string) {
	f, err := os.Open(path)
	if err != nil {
		return
	}
	defer f.Close() //nolint:errcheck // read-only file
	sc := bufio.NewScanner(f)
	for sc.Scan() {
		line := strings.TrimSpace(sc.Text())
		if line == "" || strings.HasPrefix(line, "#") {
			continue
		}
		line = strings.TrimPrefix(line, "export ")
		key, val, ok := strings.Cut(line, "=")
		key = strings.TrimSpace(key)
		if !ok || key == "" {
			continue
		}
		val = strings.TrimSpace(val)
		if len(val) >= 2 && (val[0] == '"' || val[0] == '\'') && val[len(val)-1] == val[0] {
			val = val[1 : len(val)-1]
		} else if i := inlineComment(val); i >= 0 {
			// `KEY=value   # note` — strip the trailing comment (pasted .env.example lines).
			val = strings.TrimSpace(val[:i])
		}
		if _, set := os.LookupEnv(key); !set {
			_ = os.Setenv(key, val)
		}
	}
}

// inlineComment returns the index of a `#` comment in an unquoted value, or -1.
func inlineComment(v string) int {
	if strings.HasPrefix(v, "#") {
		return 0
	}
	for i := 1; i < len(v); i++ {
		if v[i] == '#' && (v[i-1] == ' ' || v[i-1] == '\t') {
			return i
		}
	}
	return -1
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
