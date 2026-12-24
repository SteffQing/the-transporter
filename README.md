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

You need Go 1.24 or newer, and Docker for the database.

First time only (`cp` would overwrite a `.env` you already have):

```bash
cd backend
cp .env.example .env
```

Every time:

```bash
cd backend
make db        # starts Postgres in Docker
make run       # stop it with Ctrl+C
```

It is up when http://localhost:8080/healthz answers. Database changes are
applied by themselves when it starts, so after a `git pull` just run it again.

No `make` (e.g. on Windows)? Use
`docker compose -f ../deploy/docker-compose.dev.yml up -d`, then
`go run ./cmd/api`, both from `backend/`. The server reads `backend/.env` itself, and variables already set in the real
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
   `https://...` URL it prints. That URL changes on every restart. For one
   that stays, with a domain on Cloudflare (free), set it up once:

   ```bash
   cloudflared tunnel login
   cloudflared tunnel create transporter
   cloudflared tunnel route dns transporter transporter-api.robin-syndicate.xyz
   ```

   and from then on start it with:

   ```bash
   cloudflared tunnel run --url http://localhost:8080 transporter
   ```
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
| `MAIL_DRIVER` | `log` (no email, codes print in the console) or `resend` (needs `RESEND_API_KEY`) |
| `PAYMENT_PROVIDER` | `mock` or `kuda` |
| `LATE_CANCEL_REFUND` | What a rider who cancels a paid booking late gets back. `24h:75,2h:50` is 75% under 24 hours before pickup and 50% under 2 hours. Blank: always the full fare |
| `FIREBASE_SERVICE_ACCOUNT_JSON` | Path of the Firebase service account key, for push notifications. `../firebase-service-account.json` when it sits in the repo's root folder (ignored by git). Blank: push is off |
| `IDENTITY_PROVIDER` | `manual` (NIN slip reviewed in admin) or `ninja` (hosted NIN + selfie + liveness) |
| `PLACES_PROVIDER` | `pelias` (default; uses `ORS_API_KEY` plus optional Overpass) or `google` (requires `GOOGLE_PLACES_API_KEY`; enable Places API and Geocoding API) |
| `ROUTING_PROVIDER` | `ors` (default), `osrm` (uses `ROUTING_BASE_URL`), or `google` (requires `GOOGLE_ROUTES_API_KEY`; enable Routes API) |
| `PLACES_FALLBACK` | Used while Google places is down, over its limit or unbilled: `pelias` (default) or `none`. The app is told to show the open map then (`GET /v1/map-config`). |
| `ROUTING_FALLBACK` | Used while Google routes is down: `ors` (default), `osrm` or `none`. |
| `ROUTING_BASE_URL` | Optional self-hosted OSRM URL. Used when `ROUTING_PROVIDER=osrm`. |
| `OVERPASS_URL` / `GEOCODER_BASE_URL` | OpenStreetMap supplements/configuration for the Pelias/Photon and ORS/OSRM paths. Google Routes uses the selected coordinates directly. |

### Mobile map renderer

The Android app's Google renderer is the **Maps JavaScript API inside a WebView** (not the native Maps SDK). It reads the key from the Gradle property `transporter.googleMapsApiKey` and embeds it in the APK.

For a no-billing prototype, use Google's [Maps Demo Key](https://developers.google.com/maps/documentation/javascript/demo-key). It supports Maps JavaScript rendering, Places API (New), and Routes `computeRoutes`, with a limit of 100 requests per day per supported API. It is for testing/prototyping, not production; Place Photos and some other Places fields are unavailable.

For a local Android debug build:

```bash
export GOOGLE_MAPS_DEMO_KEY='your-demo-key'
cd android
./gradlew :app:assembleDebug \
  -Ptransporter.mapProvider=google \
  -Ptransporter.googleMapsApiKey="$GOOGLE_MAPS_DEMO_KEY"
```

For the rolling GitHub Actions Android release, add the demo key under **Settings -> Secrets and variables -> Actions -> Secrets** as `GOOGLE_MAPS_ANDROID_API_KEY`. The existing `android-release.yml` workflow reads that secret and uses it for the Google WebView renderer. Also set `TRANSPORTER_MAP_PROVIDER=google` under Actions Variables. The workflow will otherwise fall back to OpenFreeMap when no Google key is configured and Google Places/Routes are not selected.

The WebView loads its map from `https://appassets.androidplatform.net/`. If using a regular Google Maps API key instead of the Google-issued Demo Key, restrict it to the Maps JavaScript API and the WebView's allowed referrer/origin where supported. The key is necessarily visible in the APK; do not use a privileged backend-only key here.

Backend Places and Routes keys are configured separately in `backend/.env` as `GOOGLE_PLACES_API_KEY` and `GOOGLE_ROUTES_API_KEY`. For a prototype, Google's Maps Demo Key can also be used for the supported Places API (New) and Routes `computeRoutes` calls, subject to the same daily limits. Never put production server keys in the APK.

The Google Places adapter currently uses Text Search because the existing app result contract requires coordinates before a result is selected. Text Search is billed per request (not as an autocomplete session); keep the app's debounce, monitor quotas, and revisit a session-token Autocomplete + Place Details flow before scaling.

The WebView renderer uses the Maps JavaScript API, so its key is a browser key: restrict it to the Maps JavaScript API (and, if you use referrer restrictions, allow the `https://appassets.androidplatform.net/` origin). Do not restrict it to an Android package and signing certificate — that restriction is only for the native Maps SDK and makes the WebView fail with an API-key error. Do not put a server Places/Routes key in the Android app. The app does not require a customer-facing web map; the admin dashboard remains map-free.

Backend switches live in `backend/.env` and are independent: for example, Google Maps + Pelias + ORS is valid, as is OpenMap + Google Places + Google Routes.

**First Kuda sandbox run: set `KUDA_DEBUG=1`.** It logs Kuda's raw replies
so we can confirm their field names. Turn it off after.
