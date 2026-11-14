# Android apps

> **Out of date.** These apps were written for the earlier on-demand design
> (quotes, going online, wallets). The backend has since moved to planned
> trips (see `docs/api.md`), so the trip, home and onboarding screens call
> endpoints that no longer exist. Sign-in, the network layer, the map and
> the theme still apply; the screens are due a rebuild against the new API.

Two apps sharing one codebase: **rider** and **driver**. Kotlin, Jetpack
Compose, Hilt, Retrofit, MapLibre (free OpenFreeMap tiles).

```
app-rider/          pick points, see fare, request, follow the trip live
app-driver/         onboarding, go online, accept offers, run the trip
  location/         foreground service streaming GPS while online
core/model/         data classes matching docs/api.md
core/network/       Retrofit API, WebSocket client, session + token refresh
core/map/           TransporterMap composable (points + live driver dot)
core/designsystem/  theme and shared UI bits (placeholder look until designs land)
feature/auth/       email OTP sign-in, used by both apps
```

Each screen is a `XScreen.kt` (UI only) plus `XViewModel.kt` (state and API calls).

## Run

1. Start the backend on your PC (`backend/README` steps).
2. Open the `android/` folder in Android Studio and let Gradle sync.
3. Pick `app-rider` or `app-driver` in the run dropdown.

`gradle.properties` sets `transporter.apiBaseUrl`. The default `http://10.0.2.2:8080/`
reaches your PC from the emulator. On a real phone, use your PC's LAN IP.

To test a full trip with one machine: run the driver app on a phone and the
rider app on the emulator, sign in with two different emails, and approve the
driver with `POST /v1/admin/drivers/{id}/approve` (see docs/api.md for making
yourself admin).

## Sentry

Set `transporter.sentryDsn.rider` / `.driver` in `gradle.properties` (or in
`~/.gradle/gradle.properties` to keep DSNs out of git). Empty means off.

## Heads-up

- Library versions are pinned to a known-good late-2024 set. Android Studio
  will offer upgrades; take them one at a time.
- Package names are `ng.transporter.*` placeholders. Change `applicationId`
  before the first Play Store upload, because it can't change afterwards.
