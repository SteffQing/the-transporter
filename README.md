# The Transporter (working name)

Journey-sharing for Nigerian cities. Riders get picked up and dropped off at
busy, well-known points; drivers fill seats along the way.

## Repo layout

```
backend/     Go API (REST + WebSocket + payment webhooks)
android/     Kotlin apps: rider and driver (see android/README.md)
web/admin/   admin dashboard (Vite + React), see web/admin/README.md
             webapp (Vite + React) and landing (Astro) come later
deploy/      Caddyfile, systemd unit, dev database, server notes
docs/        API reference and trip lifecycle
```

## Backend tour

Each feature is one package with the same three layers, so once you've read
one you can read them all:

- `handler.go`: HTTP only. Parse the request, call the service, write JSON.
- `service.go`: the business rules. No HTTP in here.
- `store.go`: the SQL. No business rules in here.

```
backend/
  cmd/api/main.go        wires everything together; start reading here
  internal/
    auth/                email OTP sign-in, JWT access + refresh tokens
    users/               GET/PATCH /v1/me
    places/              pickup points, stored road distances, fare quotes
    pricing/             fare maths (pure functions, tested)
    drivers/             apply, admin approval, go online/offline
    dispatch/            in-memory map of where online drivers are
    trip/                trip state machine, matching offers, settling payment
    wallet/              balances, ledger, top-up virtual accounts, webhooks
    payment/             bank provider interface: Mock now, Kuda stub
    realtime/            WebSocket hub (events to apps, driver location in)
    platform/            shared plumbing: db, httpx, mail, observe (Sentry)
  migrations/            SQL, applied automatically on startup
```

Small packages (`users`) keep handler and SQL in one file until they grow.

## Run the backend locally

Needs Go 1.24+ and Docker (for Postgres + PostGIS).

```bash
cd backend
make db            # start Postgres + PostGIS
go mod tidy        # first time only: fetches deps and writes go.sum
cp .env.example .env
make run           # http://localhost:8080/healthz
make test
```

With `MAIL_DRIVER=log`, OTP codes print in the console instead of being emailed.
With `PAYMENT_PROVIDER=mock`, simulate a bank transfer landing:

```bash
curl -X POST localhost:8080/v1/webhooks/payments \
  -d '{"reference":"tx1","account_number":"<from /v1/wallet/virtual-account>","amount_kobo":200000}'
```

## Decisions so far

- **Lean hosting ($1-3/month VPS):** Postgres + one Go binary + Caddy. No
  Redis (driver locations live in memory), no routing server (road distances
  between the fixed pickup points are computed once and stored).
- **Payments:** riders top up a wallet by bank transfer into a personal
  virtual account; rides are deducted automatically. Cash also allowed.
  Provider is behind an interface; Kuda first.
- **Auth:** passkeys are the main sign-in (Android + browser). Email OTP is for
  sign-up, recovery, and devices without a passkey.
- **JSON:** standard `encoding/json`. On Go 1.27+ it already runs on the v2
  engine. Switching to `encoding/json/v2` is a change in `platform/httpx` only.
- **Errors:** Sentry, enabled by setting `SENTRY_DSN`.

## Not built yet

Kuda integration (waiting on CAC), driver payouts, commission on
cash trips, push notifications (FCM), the rider web app and landing page.
