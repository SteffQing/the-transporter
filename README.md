# The Transporter (working name)

Drivers publish trips they're already making; passengers book a seat on the
route and pay after the driver approves.

```
backend/     Go API. Start at cmd/api/main.go
android/     Kotlin Android app (passenger and driver in one app)
web/admin/   admin dashboard (Vite + React)
packages/    shared design tokens (change a colour once, every app follows)
docs/        api.md, trip-lifecycle.md, review.md (decisions to check), backups.md
deploy/      server setup
```

## Run it

```bash
cd backend
make db && cp .env.example .env
go mod tidy    # first time only
make run       # http://localhost:8080/healthz
```

`make test` runs the fast tests; `make test-db` also runs the money and trip
tests against the local database.

OTP codes print in the console. Payments and identity run on mocks until
you set real keys.

## Switches (in .env)

| Setting | Options |
|---|---|
| `PAYMENT_PROVIDER` | `mock` or `kuda` |
| `IDENTITY_PROVIDER` | `manual` (NIN slip reviewed in admin) or `ninja` (hosted NIN + selfie + liveness) |

**First Kuda sandbox run: set `KUDA_DEBUG=1`.** It logs Kuda's raw replies
so we can confirm their field names. Turn it off after.
