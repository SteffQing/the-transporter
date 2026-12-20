# The Transporter (working name)

Drivers publish trips they're already making; passengers book a seat on the
route and pay after the driver approves.

```
backend/     Go API. Start at cmd/api/main.go
android/     Kotlin Android app (passenger and driver in one app)
web/admin/   admin dashboard (Vite + React)
web/landing/ public landing site for transporter.robin-syndicate.xyz (Astro)
packages/    shared design tokens (change a colour once, every app follows)
docs/        api.md, trip-lifecycle.md, review.md (decisions to check), backups.md
deploy/      server setup
```

## Run it

```bash
cd backend
make db && cp .env.example .env
make run       # http://localhost:8080/healthz
```

No `make` (e.g. on Windows)? `go run ./cmd/api` from `backend/` does the same:
the server reads `backend/.env` itself, and variables already set in the real
environment win.

`make test` runs the fast tests; `make test-db` also runs the money and trip
tests against the local database.

OTP codes print in the console. Payments and identity run on mocks until
you set real keys.

On Windows without Docker: point `DATABASE_URL` in `backend/.env` at any
PostgreSQL 16 with PostGIS (e.g. a free Neon database), then run
`go run ./cmd/api` from `backend/`.

## Try the app on a phone

The signed test APK is published to the rolling [android-latest release](https://github.com/SteffQing/the-transporter/releases/tag/android-latest).

1. Run the API on your PC (above), then expose it with a tunnel:
   `outray 8080` or `cloudflared tunnel --url http://localhost:8080` — copy the
   `https://...` URL it prints.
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

## Landing site

`web/landing` is the Astro site for https://transporter.robin-syndicate.xyz. It
also serves `/.well-known/assetlinks.json` — copied from `deploy/assetlinks.json`
at build time — so Android passkeys are tied to that domain
(`PASSKEY_RP_ID=transporter.robin-syndicate.xyz`).

```bash
cd web/landing
npm install && npm run dev      # http://localhost:4321
npm run build                   # static output in dist/
npm run deploy                  # build + wrangler deploy (Worker + custom domain)
```

## Switches (in .env)

| Setting | Options |
|---|---|
| `MAIL_DRIVER` | `log` (codes print in the console), `resend` (Resend HTTP API, needs `RESEND_API_KEY`), or `smtp` (any SMTP relay) |
| `PAYMENT_PROVIDER` | `mock` or `kuda` |
| `IDENTITY_PROVIDER` | `manual` (NIN slip reviewed in admin) or `ninja` (hosted NIN + selfie + liveness) |
| `ROUTING_BASE_URL` | Empty uses hosted OpenRouteService (needs `ORS_API_KEY`); set it (e.g. `http://osrm:5000`) to use a self-hosted OSRM with the same API. Place search uses HeiGIT Pelias with the same `ORS_API_KEY` plus an Overpass pass (`OVERPASS_URL`, optional); set `GEOCODER_BASE_URL` to a self-hosted Photon to use that instead (the public photon.komoot.io demo is throttled and ignored) |

**First Kuda sandbox run: set `KUDA_DEBUG=1`.** It logs Kuda's raw replies
so we can confirm their field names. Turn it off after.
