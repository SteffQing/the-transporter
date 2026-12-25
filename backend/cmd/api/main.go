// Command api is the backend HTTP server: REST API, WebSocket and webhooks.
// This file only wires the pieces together; logic lives in internal/.
package main

import (
	"context"
	"errors"
	"fmt"
	"log/slog"
	"net/http"
	"os"
	"os/signal"
	"path/filepath"
	"strings"
	"syscall"
	"time"

	"github.com/steffqing/the-transporter/backend/internal/admin"
	"github.com/steffqing/the-transporter/backend/internal/alerts"
	"github.com/steffqing/the-transporter/backend/internal/auth"
	"github.com/steffqing/the-transporter/backend/internal/config"
	"github.com/steffqing/the-transporter/backend/internal/consent"
	"github.com/steffqing/the-transporter/backend/internal/drivers"
	"github.com/steffqing/the-transporter/backend/internal/geo"
	"github.com/steffqing/the-transporter/backend/internal/identity"
	"github.com/steffqing/the-transporter/backend/internal/mapconfig"
	"github.com/steffqing/the-transporter/backend/internal/money"
	"github.com/steffqing/the-transporter/backend/internal/payment"
	"github.com/steffqing/the-transporter/backend/internal/platform/breaker"
	"github.com/steffqing/the-transporter/backend/internal/platform/db"
	"github.com/steffqing/the-transporter/backend/internal/platform/files"
	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
	"github.com/steffqing/the-transporter/backend/internal/platform/mail"
	"github.com/steffqing/the-transporter/backend/internal/platform/observe"
	"github.com/steffqing/the-transporter/backend/internal/platform/secret"
	"github.com/steffqing/the-transporter/backend/internal/pricing"
	"github.com/steffqing/the-transporter/backend/internal/push"
	"github.com/steffqing/the-transporter/backend/internal/realtime"
	"github.com/steffqing/the-transporter/backend/internal/routing"
	"github.com/steffqing/the-transporter/backend/internal/rules"
	"github.com/steffqing/the-transporter/backend/internal/trip"
	"github.com/steffqing/the-transporter/backend/internal/users"
	"github.com/steffqing/the-transporter/backend/internal/verification"
	"github.com/steffqing/the-transporter/backend/migrations"
)

func main() {
	slog.SetDefault(slog.New(slog.NewJSONHandler(os.Stdout, nil)))
	ctx, stop := signal.NotifyContext(context.Background(), os.Interrupt, syscall.SIGTERM)
	defer stop()
	if err := run(ctx); err != nil {
		slog.Error("fatal", "err", err)
		os.Exit(1)
	}
}

// run serves until ctx ends.
func run(ctx context.Context) error {
	cfg, err := config.Load()
	if err != nil {
		return err
	}
	sentryMW, flushSentry := observe.Init(cfg.SentryDSN, cfg.Env, cfg.Release)
	defer flushSentry()

	// ---- infrastructure ----
	pool, err := db.Open(ctx, cfg.DatabaseURL)
	if err != nil {
		return err
	}
	defer pool.Close()
	if err := db.Migrate(ctx, pool, migrations.FS); err != nil {
		return err
	}

	var mailer mail.Sender = mail.LogSender{}
	switch cfg.MailDriver {
	case "log":
	case "resend":
		if cfg.ResendAPIKey == "" {
			return errors.New("MAIL_DRIVER=resend needs RESEND_API_KEY")
		}
		mailer = mail.ResendSender{APIKey: cfg.ResendAPIKey, From: cfg.MailFrom}
	default:
		return errors.New("MAIL_DRIVER must be log or resend")
	}

	var provider payment.Provider = &payment.Mock{Lookup: func(ctx context.Context, acct string) (string, bool) {
		var name string
		err := pool.QueryRow(ctx, `SELECT full_name FROM users WHERE phone = '+234' || $1`, acct).Scan(&name)
		return name, err == nil
	}}
	if cfg.PaystackKey != "" && cfg.PaymentProvider == "mock" {
		provider = &payment.PaystackNames{Provider: provider, SecretKey: cfg.PaystackKey}
	}
	if cfg.PaymentProvider == "kuda" {
		if cfg.KudaEmail == "" || cfg.KudaAPIKey == "" || cfg.KudaAccount == "" || cfg.KudaHookUser == "" || cfg.KudaHookPass == "" {
			return errors.New("PAYMENT_PROVIDER=kuda needs KUDA_EMAIL, KUDA_API_KEY, KUDA_ACCOUNT_NUMBER, KUDA_WEBHOOK_USERNAME and KUDA_WEBHOOK_PASSWORD")
		}
		if cfg.Env == "prod" && strings.Contains(cfg.KudaBaseURL, "uat") {
			return errors.New("KUDA_BASE_URL is Kuda's test server, which is not allowed in prod")
		}
		provider = &payment.Kuda{
			BaseURL: cfg.KudaBaseURL, Email: cfg.KudaEmail, APIKey: cfg.KudaAPIKey, AccountNumber: cfg.KudaAccount,
			WebhookUsername: cfg.KudaHookUser, WebhookPassword: cfg.KudaHookPass,
			Debug: cfg.KudaDebug && cfg.Env != "prod", Client: &http.Client{Timeout: 20 * time.Second},
		}
	} else if cfg.Env == "prod" {
		return errors.New("PAYMENT_PROVIDER=mock is not allowed in prod")
	}

	box, err := secret.New(cfg.DataKey)
	if err != nil {
		return err
	}
	origins := splitCSV(cfg.CORSOrigins)
	lateCancel, err := pricing.ParseCancelSteps(cfg.LateCancelRefund)
	if err != nil {
		return fmt.Errorf("LATE_CANCEL_REFUND: %w", err)
	}
	rates := pricing.Rates{CommissionPct: cfg.CommissionPct, MaxKoboPerKm: cfg.MaxKoboPerKm, NoShowRefundPct: cfg.NoShowRefundPct, LateCancel: lateCancel}
	// The three rules in .env only start the first saved version; after that the
	// admin site changes them (internal/rules).
	if err := rules.Seed(ctx, pool, rates); err != nil {
		return fmt.Errorf("save the first fare rules: %w", err)
	}

	// ---- services ----
	tokens := auth.NewTokens(cfg.JWTSecret, cfg.AccessTTL)
	authSvc := auth.NewService(auth.Config{
		Secret: cfg.JWTSecret, OTPTTL: cfg.OTPTTL, MaxAttempts: cfg.OTPMaxAttempt, RefreshTTL: cfg.RefreshTTL,
	}, pool, tokens, mailer)
	passkeys, err := auth.NewPasskeys(auth.PasskeyConfig{
		RPID: cfg.PasskeyRPID, RPDisplayName: cfg.PasskeyRPName, Origins: splitCSV(cfg.PasskeyOrigins),
	}, authSvc)
	if err != nil {
		return err
	}
	moneySvc := money.NewService(pool, provider, box)
	if err := moneySvc.UnlockAccounts(ctx); err != nil {
		return fmt.Errorf("unlock saved account numbers: %w", err)
	}
	if !strings.EqualFold(cfg.PlacesProvider, "google") && !strings.EqualFold(cfg.PlacesProvider, "pelias") && !strings.EqualFold(cfg.PlacesProvider, "photon") && !strings.EqualFold(cfg.PlacesProvider, "openmap") {
		return errors.New("PLACES_PROVIDER must be google, pelias or photon")
	}
	if strings.EqualFold(cfg.PlacesProvider, "photon") && strings.TrimSpace(cfg.GeocoderBaseURL) == "" {
		return errors.New("PLACES_PROVIDER=photon requires GEOCODER_BASE_URL")
	}
	placesGoogle := strings.EqualFold(cfg.PlacesProvider, "google")
	if !oneOf(cfg.PlacesFallback, "pelias", "openmap", "photon", "none") {
		return errors.New("PLACES_FALLBACK must be pelias, photon or none")
	}
	places := geo.NewProvider(cfg.PlacesProvider, cfg.PlacesAPIKey, cfg.ORSAPIKey, cfg.GeocoderBaseURL)
	geoSvc := geo.NewService(places, geo.NewOverpass(cfg.OverpassURL))
	if placesGoogle {
		// Google first; the open lookup answers while Google is down and when
		// the app asks for open results (X-Map: open).
		fallback := geo.NewProvider(cfg.PlacesFallback, "", cfg.ORSAPIKey, cfg.GeocoderBaseURL)
		switch {
		case places != nil:
			geoSvc.SetFallback(fallback, breaker.New("google places", nil))
		case fallback != nil:
			slog.Warn("GOOGLE_PLACES_API_KEY is not set: place search uses the open lookup only")
			geoSvc = geo.NewService(fallback, geo.NewOverpass(cfg.OverpassURL))
		default:
			return errors.New("PLACES_PROVIDER=google requires GOOGLE_PLACES_API_KEY")
		}
	}
	if !strings.EqualFold(cfg.RoutingProvider, "google") && !strings.EqualFold(cfg.RoutingProvider, "ors") && !strings.EqualFold(cfg.RoutingProvider, "openrouteservice") && !strings.EqualFold(cfg.RoutingProvider, "osrm") {
		return errors.New("ROUTING_PROVIDER must be google, ors or osrm")
	}
	router := routing.NewRouterWithProvider(cfg.RoutingProvider, cfg.RoutesAPIKey, cfg.ORSAPIKey, cfg.RoutingBaseURL, nil)
	if strings.EqualFold(cfg.RoutingProvider, "osrm") && cfg.RoutingBaseURL == "" {
		return errors.New("ROUTING_PROVIDER=osrm requires ROUTING_BASE_URL")
	}
	if !oneOf(cfg.RoutingFallback, "ors", "openrouteservice", "osrm", "none") {
		return errors.New("ROUTING_FALLBACK must be ors, osrm or none")
	}
	if strings.EqualFold(cfg.RoutingProvider, "google") {
		// Google first; ORS (or OSRM) plans while Google is down and when the
		// app asks for open results. Each route says which one planned it.
		backup := routing.NewRouterWithProvider(cfg.RoutingFallback, "", cfg.ORSAPIKey, cfg.RoutingBaseURL, nil)
		switch {
		case router != nil:
			router = routing.NewFallback(router, backup, breaker.New("google routes", nil))
		case backup != nil:
			slog.Warn("GOOGLE_ROUTES_API_KEY is not set: routes use the open provider only")
			router = backup
		default:
			return errors.New("ROUTING_PROVIDER=google requires GOOGLE_ROUTES_API_KEY")
		}
	}
	// Route providers snap selected coordinates to their own road network.
	// The retired pickup-point feature no longer needs a separate Overpass snap.
	routeSvc := routing.NewService(router, nil)
	consents := consent.NewService(pool)
	var hosted identity.Provider
	switch cfg.IdentityProvider {
	case "ninja":
		if cfg.NinjaSecretKey == "" || cfg.NinjaFlowID == "" || cfg.NinjaWebhookKey == "" {
			return errors.New("IDENTITY_PROVIDER=ninja needs NINJA_SECRET_KEY, NINJA_FLOW_ID and NINJA_WEBHOOK_SECRET")
		}
		hosted = &identity.Ninja{BaseURL: cfg.NinjaBaseURL, SecretKey: cfg.NinjaSecretKey, FlowID: cfg.NinjaFlowID, WebhookSecret: cfg.NinjaWebhookKey}
	case "manual":
	default:
		return errors.New("IDENTITY_PROVIDER must be ninja or manual")
	}
	var uploads files.Store = files.Dir(cfg.UploadDir)
	var photos files.Store = files.Dir(filepath.Join(cfg.UploadDir, "photos"))
	if cfg.UploadBucket != "" {
		if cfg.S3Endpoint == "" || cfg.S3Region == "" || cfg.S3KeyID == "" || cfg.S3Secret == "" {
			return errors.New("UPLOAD_BUCKET needs AWS_ENDPOINT_URL_S3, AWS_REGION, AWS_ACCESS_KEY_ID and AWS_SECRET_ACCESS_KEY")
		}
		bucket := files.S3{Endpoint: cfg.S3Endpoint, Region: cfg.S3Region, Bucket: cfg.UploadBucket, KeyID: cfg.S3KeyID, Secret: cfg.S3Secret}
		papers, faces := bucket, bucket
		papers.Prefix, faces.Prefix = "verification", "photos"
		uploads, photos = &papers, &faces
	}
	checks := verification.NewService(verification.Config{
		Files: uploads, Hosted: hosted, Prod: cfg.Env == "prod",
	}, pool, consents, box)
	hub := realtime.NewHub(origins)
	fcm, err := push.NewFCM(cfg.FirebaseAccount)
	if err != nil {
		return fmt.Errorf("FIREBASE_SERVICE_ACCOUNT_JSON: %w", err)
	}
	notifier := push.New(pool, hub, fcm)
	notifier.Run(ctx)
	moneySvc.SetNotifier(notifier)
	alerter := alerts.New(pool, notifier, mailer, cfg.AdminURL)
	moneySvc.SetAlerts(alerter)
	checks.SetAlerts(alerter)
	checks.SetNotifier(notifier)
	go alerter.Run(ctx)
	tripSvc := trip.NewService(trip.Config{PayWindow: cfg.PayWindow, Rates: rates, ShareURL: cfg.ShareURL},
		pool, moneySvc, notifier, verification.NewGate(pool, consents), router)
	moneySvc.SetBookings(tripSvc)
	go tripSvc.RunWorker(ctx)
	go moneySvc.RunWorker(ctx)

	// Drivers stream their location up the WebSocket while a trip is in progress.
	hub.OnInbound(func(ctx context.Context, from httpx.Identity, msg realtime.Inbound) {
		if msg.Type == "location" && from.Role == "driver" {
			tripSvc.DriverLocation(ctx, from.UserID, msg.Lat, msg.Lng)
		}
	})

	// ---- routes ----
	guards := httpx.Guards{
		User:       tokens.Require(),
		Driver:     tokens.Require("driver"),
		Admin:      authSvc.RequireAdmin(httpx.RoleAdmin, httpx.RoleSuperAdmin),
		SuperAdmin: authSvc.RequireAdmin(httpx.RoleSuperAdmin),
	}
	mux := http.NewServeMux()
	mux.HandleFunc("GET /healthz", func(w http.ResponseWriter, r *http.Request) {
		_ = httpx.JSON(w, http.StatusOK, map[string]string{"status": "ok"})
	})
	mux.HandleFunc("GET /v1/support", func(w http.ResponseWriter, r *http.Request) {
		_ = httpx.JSON(w, http.StatusOK, map[string]string{"email": cfg.SupportEmail, "whatsapp": cfg.SupportWhatsApp})
	})
	// Which map the app shows: Google while Google answers, the open map otherwise.
	mapconfig.Routes(mux, geoSvc, routeSvc)
	mux.Handle("GET /v1/ws", guards.User(http.HandlerFunc(hub.Serve)))
	auth.NewHandler(authSvc, passkeys).Routes(mux, guards)
	users.NewHandler(pool, photos, checks).Routes(mux, guards)
	geo.NewHandler(geoSvc).Routes(mux, guards)
	routing.NewHandler(routeSvc).Routes(mux, guards)
	drivers.NewHandler(drivers.NewStore(pool), checks).Routes(mux, guards)
	consent.NewHandler(consents).Routes(mux, guards)
	verification.NewHandler(checks).Routes(mux, guards)
	money.NewHandler(moneySvc).Routes(mux, guards)
	notifier.Routes(mux, guards)
	trip.NewHandler(tripSvc).Routes(mux, guards)
	admin.NewHandler(pool, cfg.CommissionPct).Routes(mux, guards)

	srv := &http.Server{
		Addr:              cfg.HTTPAddr,
		Handler:           httpx.Chain(mux, httpx.Recover, sentryMW, httpx.Logger, httpx.CORS(cfg.CORSOrigins)),
		ReadHeaderTimeout: 10 * time.Second,
	}

	errCh := make(chan error, 1)
	go func() {
		slog.Info("listening", "addr", cfg.HTTPAddr, "env", cfg.Env)
		errCh <- srv.ListenAndServe()
	}()

	select {
	case err := <-errCh:
		if !errors.Is(err, http.ErrServerClosed) {
			return err
		}
	case <-ctx.Done():
		slog.Info("shutting down")
		shutdownCtx, cancel := context.WithTimeout(context.Background(), 10*time.Second)
		defer cancel()
		return srv.Shutdown(shutdownCtx)
	}
	return nil
}

func splitCSV(s string) []string {
	var out []string
	for _, p := range strings.Split(s, ",") {
		if p = strings.TrimSpace(p); p != "" {
			out = append(out, p)
		}
	}
	return out
}

// oneOf reports whether v is one of the options, ignoring case and spaces.
func oneOf(v string, options ...string) bool {
	v = strings.TrimSpace(v)
	for _, o := range options {
		if strings.EqualFold(v, o) {
			return true
		}
	}
	return false
}
