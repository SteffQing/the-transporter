# Android app

> The splash, onboarding and shared dashboard are implemented against the
> planned-journeys API. The dashboard is a single screen for both account roles;
> rider and driver mode-specific sections are shown or hidden in that shared UI.

One app for both passengers and drivers: **Transporter**. Kotlin, Jetpack
Compose, Hilt, Retrofit, Google Maps SDK first, with MapLibre (free OpenFreeMap
tiles) as the fallback.

```
app/                     the whole app (one module)
  src/main/kotlin/ng/transporter/
    app/                 TransporterApp (Application) and MainActivity (navigation)
    onboarding/          splash, intro, create account, email code, passkey offer,
                         login, driver ID check, your car, welcome
    auth/                passkeys (Android Credential Manager)
    rider/               shared DashboardScreen, passenger search and trip flows
    driver/              publish route, requests, the trip on the road, location sharing
    booking/             ride details from search, the booking (pay, cancel, rate)
    papers/              NIN, licence and vehicle papers
    money/               bank account and money history
    push/                push notifications (Firebase)
    account/             pages opened from Profile
    model/               data classes matching docs/api.md
    network/             Retrofit API, WebSocket client, session + token refresh,
                         map choice, saved answers (ResponseCache)
    ui/                  theme, tokens, forms, the road, 3D art, TransporterMap
```

Each screen is an `XScreen.kt` (UI only) plus an `XViewModel.kt` (state and
API calls), both in the same folder.

## Who sees what

First launch: splash → 3-page intro (ride or drive on the last page) → Create account
(full name, email, phone) → 6-digit email code → optional passkey offer →
for drivers, an NIN/selfie ID check and the "Your car" form (which applies them
as a driver) → the car drives off and Home opens. Returning signed-out users go
from splash to Login: **Sign in with passkey** first, email code as fallback.
Signed-in riders and drivers land on the same rider/DashboardScreen.kt; driver accounts can switch between rider and driver modes inside that screen. Full spec:
`docs/design/ONBOARDING_FLOW.md`.

## Run

1. Start the backend on your PC (steps in the root `README.md`).
2. Open the `android/` folder in Android Studio and let Gradle sync.
3. Pick `app` in the run dropdown.

`gradle.properties` sets `transporter.apiBaseUrl`. The default `http://10.0.2.2:8080/`
reaches your PC from the emulator (debug builds allow plain HTTP). A release build on a
real phone needs an HTTPS URL: run the backend on your PC, tunnel it with outray
(`outray 8080`), set the GitHub repository variable `TRANSPORTER_API_BASE_URL` to the
tunnel URL, and run the `Android test release` workflow. The signed APKs land on the
rolling `android-latest` GitHub Release. Edit the variable and re-run the workflow
whenever the tunnel URL changes.

To test a full trip with one machine: run the app on two devices/emulators and
sign in with two different emails. Use "Become a driver" on the second account,
then approve the driver with `POST /v1/admin/drivers/{id}/approve` (see
docs/api.md for making yourself admin).

## Tests & CI

You don't need Android Studio for this: tests and builds run on GitHub Actions.
`.github/workflows/ci.yml` tests and builds the app on every push/PR (artifacts and an
"Android build sizes" table are in the run). `.github/workflows/android-emulator.yml`
runs the emulator smoke suite only when a PR has the `emulator` label or when started by
hand. `.github/workflows/android-release.yml` builds the signed test APKs published to
GitHub Releases (on push to `main`, or by hand after changing
`TRANSPORTER_API_BASE_URL`). See `TESTING.md` for the plan and `CLAUDE.md` for working notes.

## Sentry

Set `transporter.sentryDsn` in `gradle.properties` (or in
`~/.gradle/gradle.properties` to keep the DSN out of git). Empty means off.

## Heads-up

- rider/HomeScreen.kt was the retired stop-based, on-demand screen and has been removed. Do not recreate that flow.
- driver/DriverHomeScreen.kt has been removed too; both roles use rider/DashboardScreen.kt.
- Library versions are pinned to a known-good set. Android Studio will offer upgrades; take them one at a time.
- Package names are `ng.transporter.*` placeholders. Change applicationId before the first Play Store upload, because it cannot change afterwards.
