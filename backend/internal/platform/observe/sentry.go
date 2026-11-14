// Package observe sets up error tracking (Sentry).
package observe

import (
	"log/slog"
	"net/http"
	"time"

	"github.com/getsentry/sentry-go"
	sentryhttp "github.com/getsentry/sentry-go/http"

	"github.com/steffqing/the-transporter/backend/internal/platform/httpx"
)

// Init starts Sentry if a DSN is set and returns the HTTP middleware plus a
// flush function to call on shutdown. With no DSN both are no-ops.
func Init(dsn, env, release string) (middleware func(http.Handler) http.Handler, flush func()) {
	noop := func(h http.Handler) http.Handler { return h }
	if dsn == "" {
		slog.Info("sentry disabled (no SENTRY_DSN)")
		return noop, func() {}
	}
	err := sentry.Init(sentry.ClientOptions{
		Dsn:              dsn,
		Environment:      env,
		Release:          release,
		TracesSampleRate: 0.05, // a little performance data, well inside the free quota
	})
	if err != nil {
		slog.Error("sentry init failed", "err", err)
		return noop, func() {}
	}

	httpx.ReportError = func(r *http.Request, err error) {
		if hub := sentry.GetHubFromContext(r.Context()); hub != nil {
			hub.CaptureException(err)
			return
		}
		sentry.CaptureException(err)
	}

	mw := sentryhttp.New(sentryhttp.Options{Repanic: true}).Handle
	return mw, func() { sentry.Flush(2 * time.Second) }
}
