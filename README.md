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

On Windows without `make` or Docker: install PostgreSQL 16 with PostGIS, create the
`transporter` user and `transporter` database (password `transporter`), then run
`go mod tidy && go run ./cmd/api` from `backend/` — every setting has a dev default.

## Try the app on a phone

The signed test APK is published to the rolling [android-latest release](https://github.com/SteffQing/the-transporter/releases/tag/android-latest).

1. Run the API on your PC (above), then expose it with outray:
   `outray login` (once), then `outray 8080` — copy the `https://...` URL it prints.
2. Point the app at that URL through the repository variable
   `TRANSPORTER_API_BASE_URL` (Settings -> Secrets and variables -> Actions ->
   Variables), then run the release workflow:

   ```bash
   gh variable set TRANSPORTER_API_BASE_URL --body https://<your-tunnel>/
   gh workflow run android-release.yml --ref main
   ```

   When the tunnel URL changes, edit the variable and run the workflow again.
   Nothing is hard-coded in the repo.
3. Download `transporter-arm64-v8a.apk` from the release on the phone
   (`transporter-armeabi-v7a.apk` is for older 32-bit phones). OTP codes print in
   the backend console.

Release builds are signed with a committed test key (`android/sideload-release.p12`)
so they install on a phone; the Play upload key is supplied separately (see
`android/CLAUDE.md`).

## Switches (in .env)

| Setting | Options |
|---|---|
| `PAYMENT_PROVIDER` | `mock` or `kuda` |
| `IDENTITY_PROVIDER` | `manual` (NIN slip reviewed in admin) or `ninja` (hosted NIN + selfie + liveness) |

**First Kuda sandbox run: set `KUDA_DEBUG=1`.** It logs Kuda's raw replies
so we can confirm their field names. Turn it off after.
