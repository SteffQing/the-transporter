# Android app

> **Out of date.** The screens were written for the earlier on-demand design
> (quotes, going online, wallets). The backend has since moved to planned
> trips (see `docs/api.md`), so the trip, home and onboarding screens call
> endpoints that no longer exist. Sign-in, the network layer, the map and
> the theme still apply; the screens are due a rebuild against the new API
> and the designs.

One app for both passengers and drivers: **Transporter**. Kotlin, Jetpack
Compose, Hilt, Retrofit, MapLibre (free OpenFreeMap tiles).

```
app/                     the whole app (one module)
  src/main/kotlin/ng/transporter/
    app/                 TransporterApp (Application) and MainActivity (navigation)
    auth/                email OTP + passkey sign-in
    rider/               passenger screens: pick points, request, follow the trip live
    driver/              driver screens: onboarding, go online, accept offers, run the trip
      LocationService    foreground service streaming GPS while online
    model/               data classes matching docs/api.md
    network/             Retrofit API, WebSocket client, session + token refresh
    ui/                  theme, tokens, shared UI pieces, TransporterMap
```

Each screen is an `XScreen.kt` (UI only) plus an `XViewModel.kt` (state and
API calls), both in the same folder.

## Who sees what

A new account is a passenger (`role = rider`) and opens on the passenger home.
"Drive with us" on that screen starts driver onboarding in the same app. Once
the account is a driver (`role = driver`), the app opens on the driver side
(onboarding until approved, then driver home). A driver can switch to the
passenger side from "Switch to riding"; the backend lets a driver book a seat
too.

## Run

1. Start the backend on your PC (`backend/README` steps).
2. Open the `android/` folder in Android Studio and let Gradle sync.
3. Pick `app` in the run dropdown.

`gradle.properties` sets `transporter.apiBaseUrl`. The default `http://10.0.2.2:8080/`
reaches your PC from the emulator. On a real phone, use your PC's LAN IP.

To test a full trip with one machine: run the app on two devices/emulators and
sign in with two different emails. Use "Drive with us" on the second account,
then approve the driver with `POST /v1/admin/drivers/{id}/approve` (see
docs/api.md for making yourself admin).

## Tests & CI

You don't need Android Studio for this: tests and builds run on GitHub Actions.
`.github/workflows/ci.yml` tests and builds the app on every push/PR (artifacts and an
"Android build sizes" table are in the run). `.github/workflows/android-emulator.yml`
runs the emulator smoke suite only when a PR has the `emulator` label or when started by
hand. See `TESTING.md` for the plan and `CLAUDE.md` for working notes.

## Sentry

Set `transporter.sentryDsn` in `gradle.properties` (or in
`~/.gradle/gradle.properties` to keep the DSN out of git). Empty means off.

## Heads-up

- Library versions are pinned to a known-good late-2024 set. Android Studio
  will offer upgrades; take them one at a time.
- Package names are `ng.transporter.*` placeholders. Change `applicationId`
  before the first Play Store upload, because it can't change afterwards.
