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
| `PLACES_PROVIDER` | `pelias` (default; uses `ORS_API_KEY` plus optional Overpass) or `google` (requires `GOOGLE_PLACES_API_KEY`; enable Places API and Geocoding API) |
| `ROUTING_PROVIDER` | `ors` (default), `osrm` (uses `ROUTING_BASE_URL`), or `google` (requires `GOOGLE_ROUTES_API_KEY`; enable Routes API) |
| `ROUTING_BASE_URL` | Optional self-hosted OSRM URL. Used when `ROUTING_PROVIDER=osrm`. |
| `OVERPASS_URL` / `GEOCODER_BASE_URL` | OpenStreetMap supplements/configuration for the Pelias/Photon and ORS/OSRM paths. Google Routes uses the selected coordinates directly. |

### Mobile map renderer

The native map renderer is selected at Android build time, independently of backend Places and Routes:
- Google Maps (default): `./gradlew assembleDebug -Ptransporter.mapProvider=google -Ptransporter.googleMapsApiKey=YOUR_ANDROID_RESTRICTED_KEY`
- OpenFreeMap/MapLibre fallback: `./gradlew assembleDebug -Ptransporter.mapProvider=openmap`

The Android key must be restricted to the app package and signing certificate. Configure the release workflow with the `GOOGLE_MAPS_ANDROID_API_KEY` Actions secret and the `TRANSPORTER_MAP_PROVIDER=google` repository variable. If the secret is absent and neither backend Google data provider is selected, release builds deliberately fall back to OpenFreeMap. Set `TRANSPORTER_PLACES_PROVIDER` and `TRANSPORTER_ROUTING_PROVIDER` to match the backend's provider settings. Google Places/Routes results must be displayed on Google Maps under Google's platform terms. Backend Places/Routes keys are separate server-side secrets and must never be embedded in the APK.

The Google Places adapter currently uses Text Search because the existing app result contract requires coordinates before a result is selected. Text Search is billed per request (not as an autocomplete session); keep the app's debounce, monitor quotas, and revisit a session-token Autocomplete + Place Details flow before scaling.

Restrict the Google Maps key to the Android package and signing certificate. Do not put a server Places/Routes key in the Android app. The app does not require a customer-facing web map; the admin dashboard remains map-free.

Backend switches live in `backend/.env` and are independent: for example, Google Maps + Pelias + ORS is valid, as is OpenMap + Google Places + Google Routes.

**First Kuda sandbox run: set `KUDA_DEBUG=1`.** It logs Kuda's raw replies
so we can confirm their field names. Turn it off after.
