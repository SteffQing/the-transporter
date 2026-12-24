# Android app — working notes

# Current product architecture (20 Dec 2026)

- One native Android app: Kotlin + Jetpack Compose. Do not use Expo or create separate rider/driver mobile apps.
- Both account roles enter the same rider/DashboardScreen.kt. Role-specific sections belong in this shared dashboard and should be conditionally shown/hidden; do not create a second home screen for drivers.
- rider/HomeScreen.kt was the retired on-demand screen and has been deleted. Do not restore its pickup-point/fare-quote/wallet request flow.
- Home is the open-road scene (still, never animated) with the Ride/Drive switch. Rejected and not to return: popular or usual routes, "No trips yet" and "Driving somewhere" cards, and the passenger ticket on the driver's side.
- driver/DriverHomeScreen.kt, the old online/offer dispatch screen, has been deleted. That model is not the planned-journey product; do not restore it.
- The driver half of Home is rider/DriverHome.kt: publish form, Upcoming Trip note, requests. A trip in progress is driver/DriverTripScreen.kt. Build further trip management against the driver's pre-planned route, not on-demand dispatch.

## Design-token enforcement

- packages/tokens/tokens.json is the only source of truth for visual values: colours, gradient definitions and stops, typography, radii, spacing, touch targets, motion and reusable component dimensions.
- Never hard-code Brush.linearGradient, gradient stop colours, Color(...), 300.dp, arbitrary dp/sp dimensions, radii or motion durations in a screen. Add a named token first, regenerate with the token build script, and use the generated T* constant.
- If a value is a one-off layout measurement (such as the intro illustration height), add a descriptive token rather than disguising it as a spacing multiplier.
- Gradients are allowed only when the design calls for them; their stops must always come from tokens.json and be consumed through TGradient/gradientBrush().


One app for passengers and drivers: Gradle module `:app`, package root `ng.transporter`.
Kotlin + Jetpack Compose + Hilt + Retrofit + MapLibre + Google Maps SDK. minSdk 26, compile/target 35, Java 17.

**State of the code:** the **splash and onboarding flow** are built against the
planned-trips API and the designs in `docs/design/` (spec: `docs/design/ONBOARDING_FLOW.md`).
The **rider dashboard** (`rider/DashboardScreen.kt` + `DashboardViewModel.kt`) is
built against the planned-trips API: Home, Trips, Profile tabs. Rider Home has the
trip form (snake calendar and seats sheet, up to `MAX_BOOKING_SEATS`, the largest vehicle; either end
can be picked first), the next-trip ticket and Trips near you. Driver Home
has the same form to publish, the Upcoming Trip note and riders waiting for an answer. From/To push the place search (`rider/LocationSearchScreen.kt` + `LocationSearchViewModel.kt`), one screen for riders and drivers with four steps (`SearchStep`): START (map with both ends floating on it and a dot where the person is), TYPE (`GET /v1/places/search`, each match numbered on the map and in the list, art picked by `kind`), PIN (move the map under a pin, named by `GET /v1/places/reverse`) and ROUTE (`GET /v1/routes` drawn between both ends). It never shows vehicles, a date or seats. Its one button hands a `PickedRoute` to `DashboardViewModel.routePicked`, and Date and Seats hop once on Home; leaving early changes nothing there. `spreadPins` keeps close pins apart for the zoom on screen. The current place is cached by `rider/CurrentPlaceCache.kt`. The Trips tab (`rider/MyTrips.kt`) lists My rides, or My drives in Drive mode: Coming up first, then months newest first, with a detail sheet per trip. It shows only what the API returns: no refund on a cancelled booking and no driver earnings. Find my ride pushes `rider/SearchResultsScreen.kt` (rides over a living map). Choosing a ride opens `booking/RideDetailsScreen.kt`, which asks for the seats, then `booking/BookingScreen.kt` (pay by transfer, cancel, rate). Pickup points are gone from the app and the database: a trip stop carries its own name, city and coordinates. Starting a trip opens `driver/DriverTripScreen.kt`: next pick-up, boarding codes, no-shows, end of trip. `driver/LocationService.kt` shares the position while a trip is in progress. Publishing goes from Driver Home to `driver/DriverPublishRouteScreen.kt`: the day and seats picked on Home are fixed there, and the driver picks a route and a time (leave between 6 AM and 6 PM Lagos time, arrive by 8 PM, as the server checks).
The network layer, session storage, theme and tokens are current and tested.

## Build & test — CI is the only build machine

There is no JDK or Android SDK on the development laptop. GitHub Actions is the build
and test loop. After pushing, read results with:

    gh run list --workflow CI
    gh run view --log-failed

The `android` job runs on GitHub-hosted `ubuntu-latest` (Android SDK + Java 17 preinstalled).

    ./gradlew :app:testDebugUnitTest         # all JVM tests: unit, network, ViewModel, Compose UI (Robolectric)
    ./gradlew :app:assembleDebug             # debug APK
    ./gradlew :app:bundleRelease             # AAB for Play
    ./gradlew :app:assembleRelease           # minified + resource-shrunk APK
    ./gradlew :app:assembleDebugAndroidTest  # compile instrumented tests (no emulator needed)
    ./gradlew :app:connectedDebugAndroidTest # instrumented tests — needs an emulator/device

Workflows:
- `.github/workflows/ci.yml` → job `android`: JVM tests, instrumented-test compile, debug APK,
  release AAB + APK on every push/PR; uploads artifacts, prints artifact sizes in the job
  summary. Can be run by hand: Actions → CI → Run workflow.
- `.github/workflows/android-emulator.yml`: emulator smoke tests (API 30, GitHub
  `ubuntu-latest`). Runs **only** when a PR has the `emulator` label (also on later pushes
  while the label stays), or by manual `workflow_dispatch`. Never on ordinary pushes.
- `.github/workflows/android-release.yml`: builds signed release APKs and publishes them
  to the rolling `android-latest` GitHub Release (on push to `main`, and by manual
  `workflow_dispatch`). The backend URL comes from the repository variable
  `vars.TRANSPORTER_API_BASE_URL`, passed as `-Ptransporter.apiBaseUrl=...`; if the
  variable is unset the job skips with a warning. This is how the user tests on a real
  phone, usually against their PC backend tunnelled with outray (`outray 8080`).
  Release signing: a real Play upload key can be passed with
  `-Ptransporter.releaseKeystore=<path>` plus `transporter.releaseKeystorePassword`,
  `transporter.releaseKeyAlias`, `transporter.releaseKeyPassword`. Without one, release
  builds are signed with the committed `android/sideload-release.p12` key, whose password
  is public on purpose (test builds only — Play never accepts it as an upload key).
  Never commit a real upload key. `build.gradle.kts` adds a missing trailing `/` to the
  base URL and rejects non-http(s) values.

## Layout

Required prefix: `app/src/main/kotlin/ng/transporter/`. Below it, one folder per area:

    app/          TransporterApp (Application + Hilt AppModule), MainActivity (AppNavHost)
    onboarding/   Routes, splash, intro carousel, create account, email code, privacy,
                  passkey offer, login, driver ID check, your car, welcome (the car drives off)
                  (+ draft/validation)
    auth/         Passkeys (Credential Manager wrapper used by onboarding)
    rider/        DashboardScreen/ViewModel (Home/My rides/Profile), LocationSearchScreen/
                  ViewModel, SearchResultsScreen/ViewModel, UserLocation, LocationAccess;
                  Home pieces: HomeHeader, RideForm, SnakeCalendar, SeatsSheet, NextTripTicket,
                  NearbySection, DriverHome, UpcomingNote, MyTrips
    driver/       DriverTripScreen/ViewModel (on the road), publish and requests screens,
                  LocationService (foreground GPS)
    booking/      RideDetailsScreen/ViewModel (a ride from search, ask for seats),
                  BookingScreen/ViewModel (pay, cancel, rate), Ticket, Stars
    papers/       NIN, licence and vehicle papers screens
    money/        BankAccountScreen/ViewModel, MoneyHistoryScreen/ViewModel
    push/         Push, PushService (Firebase messaging)
    account/      Pages opened from Profile: Your details, Payment, Settings (grouped list) with its
                  own Email and Passkeys pages, Your vehicle (one, with its papers on the same page; delete and add again, never edit; deleting withdraws its papers), Support and Safety (grouped rows, FAQ accordions),
                  trusted contacts, notifications; PhotoSheet (profile photo, saved with Your details)
    model/        @Serializable data classes matching docs/api.md
    network/      TransporterApi (Retrofit), NetworkModule, SessionStore, RealtimeClient, AuthInterceptors,
                  MapChoice, ResponseCache
    ui/           Theme.kt (buttons/components), Forms.kt (AppTextField, OtpInput,
                  BackButton), ListGroup.kt (GroupTitle, ListGroup, GroupRow, ExpandableRow/FaqRow:
                  rows inside one rounded surface, accordions), Markdown.kt (legal texts from the API), Road.kt (the road behind every sign-up step), Logo.kt, Tokens.kt
                  (generated — never edit by hand), Skeleton.kt (shimmer blocks),
                  TransporterMap.kt (picks Google or MapLibre from `MapChoice`; its MapLibre side uses the OpenFreeMap Positron style, default
                  attribution/logo off, manual OSM credit that must stay, folded into a small ⓘ by `MapCredit.kt` that shows the words when tapped), GoogleTransporterMap.kt (native Google Maps SDK, reports onMapLoaded to `MapChoice`),
                  LivingMap.kt (coloured map with a vehicle on the route, day and night),
                  AppIcons.kt (Phosphor icons), Artwork.kt (3D art). Licences for the font and
                  icons are in `assets/licenses`

Tests mirror this under `app/src/test/kotlin/ng/transporter/...`; shared fakes and sample
builders live in `app/src/test/kotlin/ng/transporter/testing/Fakes.kt`.
Instrumented smoke tests: `app/src/androidTest/kotlin/...`.
Test plan and per-screen checklist: `TESTING.md`.

## App rules

- **One app, one navigation graph** (`MainActivity.kt`, routes in
  `onboarding/Routes.kt`): start at `splash`. Signed in → `rider/home` for both roles
  (`Routes.DRIVER_HOME` is the same route). Signed out → first launch (intro not seen): intro carousel → create
  account → email code → optional passkey offer → `welcome` or (driver) `driver/id`
  → `driver/car` → `welcome`, which opens Home. Returning (intro seen): `login` (passkey first, email
  code fallback). Session cleared in the dashboard area → back to `login`.
- **Every screen paints its own opaque background** — rule: use `ScreenColumn` or `RoadScreen`
  (which fills `TColor.background`), or for a custom root put
  `.fillMaxSize().background(TColor.background)` on the root container (`SplashScreen`
  uses `TColor.primary`). Never rely on the `Surface` behind the `NavHost`: route
  push/pop transitions keep the outgoing screen on screen (30% drift, 0.96 opacity)
  while the incoming one slides over it, so a transparent root double-exposes both
  screens. `ui/ScreenBackgroundRuleTest` fails CI if a `*Screen.kt` breaks this rule.
- **Onboarding state**: `OnboardingDraft` (Hilt singleton) carries role, name, phone,
  email and privacy-notice version across the flow; `IntroStore` remembers the intro
  was seen. `CodeViewModel` saves the session, PATCHes name/phone, records the privacy
  consent and decides the next route (passkey offer only when `/v1/auth/passkeys` is
  empty). Real backend calls only — no mocks in production.
- **Screens** are `XScreen.kt` (UI) + `XViewModel.kt` (state + API) in the same folder.
  Screens accept `vm: XViewModel = hiltViewModel()` so tests can pass a constructed VM.
  For any screen that renders `TransporterMap`, keep a map slot parameter (a composable
  lambda defaulting to `TransporterMap`) so Robolectric tests never load MapLibre's native
  library. Don't construct `MapView` inside a screen directly.
- **DI**: `TransporterApp.kt` provides `ApiConfig` from `BuildConfig`. `NetworkModule`
  provides `Json`, `OkHttpClient`, `TransporterApi`, `SessionStore`. `SessionStore` is an
  interface: `DataStoreSessionStore` in the app, `InMemorySessionStore` in tests.
  `RealtimeClient` and `Passkeys` are `open` so tests can subclass them (`FakeRealtime`,
  `FakePasskeys`).
- **Which map: Google first, OpenFreeMap (MapLibre) as the fallback, switching by itself.**
  There is no provider flag. A build with `-Ptransporter.googleMapsApiKey` set (`BuildConfig.GOOGLE_MAPS_API_KEY`,
  from the `GOOGLE_MAPS_ANDROID_API_KEY` Actions secret in release builds) prefers Google
  (`buildPrefersGoogle()` is true when the key is not blank); `network/MapChoice.kt` (Hilt singleton, a
  `StateFlow<MapKind>` GOOGLE or OPEN) decides at run time. It starts on Google when the build prefers it,
  else on the open map; `MainActivity` calls `start()` in `onStart` and `stop()` in `onStop`, which asks
  `GET /v1/map-config` (`{"map":"google"|"open"}`, public) at once (app start and coming back to the
  foreground) and every 5 minutes while the app is open; a failed call keeps the current choice.
  A Google map that has not reported `setOnMapLoadedCallback` within 8 s (`GOOGLE_LOAD_TIMEOUT_MS`, a plain
  constant, not a visual token) calls `googleFailed()`: OPEN for the rest of the app session, and a later
  "google" from map-config cannot undo it. Once any Google map has loaded, a later slow one is not judged.
  `TransporterMap` reads `LocalMapChoice` (provided by `MainActivity`; null in tests and previews means the
  build's preference) and recomposes into the other map when the choice changes; `LivingMap` and the screens
  go through it, so keep the map slot parameters. `MapHeaderInterceptor` adds `X-Map: open` to every request
  while the choice is OPEN (the places/routes endpoints must see it, so Google results only ever appear on a
  Google map); nothing is sent while Google shows. `/v1/routes` results carry `provider` ("google", "ors", ...).
  Publishing a trip can answer 409 `route_provider_changed` ("The map service changed. Pick your route
  again."): `DriverPublishViewModel` shows that message, clears the picked route and loads the routes again.
  Tests: `MapChoiceTest` (+ `MapHeaderInterceptorTest`), `DriverPublishViewModelTest`, `DriverPublishRouteScreenTest`.
- **Saved answers (no skeleton on every open):** `network/ResponseCache.kt` keeps the last answer to a screen's calls on the phone, per signed-in person (`DiskResponseCache`, app cache folder), wiped on sign-out. `DashboardViewModel` draws saved answers first (`showSaved`) and refreshes behind them; a failed refresh keeps them on screen instead of an error, and skeletons show only when nothing was saved. New screens that load on every open should follow the same pattern. Tests use `MemoryResponseCache` or `ResponseCache.None`.
- **Live connection and refresh after reconnect:** `network/RealtimeClient.kt` keeps one socket to `/v1/ws` (one loop owns it, a new one opens only after the old one is gone, calls from an old socket are ignored). Between tries it waits with `Backoff` (doubling from 1 s to 30 s, equal jitter), reset once a socket stayed up 30 s. `NetworkSignal` (the default network, from ConnectivityManager) drops the socket when the network goes and tries at once when one comes back; `start()` while already running (MainActivity `onStart`) also tries at once. A 401 on the handshake is normal: OkHttp's `TokenRefresher` refreshes and retries by itself; if a 401 still comes back the loop waits for a session when signed out, uses a newer token at once, or backs off. `connected` is a `StateFlow<Boolean>`. Each time a socket opens after an earlier one ended or a try failed, the client puts `ServerEvent.Reconnected` on `events`; that is the one refresh signal. `DashboardViewModel` (bookings, driver trips and riders, quietly behind what is shown, saved answers included, and a full load if nothing loaded yet), `BookingViewModel` and `DriverTripViewModel` look again over REST when they see it. New screens that show trips or bookings do the same instead of guessing. Tests: `RealtimeClientTest` (fake sockets, virtual time), `FakeRealtime.setConnected(false/true)` in ViewModel tests.
- **Driver positions are never shown as live when they are not** (`model/LiveFix.kt`). A `LiveFix` is a position plus when it was true on this phone's clock (`FixClock` reads the server's `at` and corrects for a phone clock set wrong). `fixState`: LIVE up to 60 s (`FIX_STALE_AFTER_MS`), STALE after that or whenever the socket is down, LOST after 5 min (`FIX_LOST_AFTER_MS`), NONE without a position. `fixWords` says "Updated 20 s ago" or "Location hasn't updated since 10:42." `ui/LiveStatus.kt` has `FixLine` (a dot that breathes only while live) and `rememberNow()`; `MapLook.driverDimmed` draws the driver's pin faint on both maps. With no position there is no pin. The passenger sees this on `BookingScreen` while a paid trip is on the road (`booking/LiveDriver.kt`, from `GET /v1/trips/{id}` `location` and `trip.location` events); the driver sees their own GPS age on `DriverTripScreen` (`LocationService.position` is a `LiveFix`), plus a warning while riders can't see them.
- **Errors** shown to users come from `Throwable.userMessage()`. Money is kobo; display
  with `formatNaira()`. One-off navigation/events from a ViewModel go through a
  `Channel` exposed as a `Flow` (see `DashboardViewModel.openTrip`).
- **Design core / tokens**: `packages/tokens/tokens.json` is the single source of truth
  for colour, gradients, type, radius, space, touch and motion; the human-readable guide
  is `docs/design/DESIGN_CORE.md`. Never hard-code a hex, font size, spacing or radius in
  Compose. Edit `tokens.json`, then run `npm run build` in `packages/tokens/` (writes
  `android/app/src/main/kotlin/ng/transporter/ui/Tokens.kt` — `TColor`, `TGradient`,
  `TType`, `TRadius`, `TSpace`, `TTouch`, `TMotion` — and the web tokens). Screen headers
  use `TText.heading`; gradients use `gradientBrush(TGradient.brand|glow)`; form fields
  use `TColor.field`. Components live in `ui/Theme.kt` (`PrimaryButton`, `SecondaryButton`,
  `DestructiveButton`, `Badge`, `Card`, `SpreadRow`, `ScreenColumn`, `ErrorText`).
- **Motion** (root `DESIGN.md` §3): never hard-code a duration/easing/distance — use
  `TMotion.Duration.*`, `TMotion.Distance.*`, `TMotion.stagger` etc. and the helpers in
  `ui/Motion.kt` (`Motion.standard`, `Motion.emphasized`, ...). Read
  `rememberReducedMotion()` and collapse durations to `TMotion.Duration.reduced`, drop
  transforms and keep opacity only when it is true. `TransporterTheme` provides it as
  `LocalReducedMotion`. Screen changes stay calm; illustrations may loop gently and small
  taps may use `Motion.playful()`, always with a still version for reduced motion. Onboarding's intro pager (`IntroScreen.kt`) is the reference
  implementation of §3.4. Route push/pop transitions live on the `NavHost` in
  `MainActivity.kt` (§3.5, reduced motion = fade `fast`); shared buttons, BackButton and
  RoleCard use `pressFeedback` (§3.6); focus rings and cards fade `fast`; screens in `Routes.ON_THE_ROAD` fade into each other so the road stays still.

## Size & performance (low- and mid-range Android phones)

- Release keeps R8 (`isMinifyEnabled = true`) and resource shrinking
  (`isShrinkResources = true`). Never turn them off. Keep `proguard-rules.pro` to the
  minimum; check release behaviour before adding keep rules.
- Play receives the `.aab` (`bundleRelease`); Play splits by CPU architecture, density
  and language automatically. APKs are split per ABI in `app/build.gradle.kts`
  (`arm64-v8a`, `armeabi-v7a`, plus `x86_64` for emulators) so each sideloaded APK
  carries only one copy of MapLibre's native library — never switch back to a
  universal APK; it was 48 MB.
- Don't add a dependency unless nothing existing does the job — every library costs app
  size and startup time. No extra map, image-loading, JSON, DI or state libraries.
- Use `LazyColumn`/`LazyRow` with `key` for lists; keep composables cheap; no I/O or
  allocations in composition; no blocking calls on the main thread; remember lambdas
  passed to children when needed to avoid recomposition.
- MapLibre is the heaviest native dependency: one `MapView` per screen, released in
  `onDispose` (pattern already in `TransporterMap.kt`). Don't add another map SDK. Keep
  the map out of Compose previews and JVM tests (see the map slot rule above).
- **Size budget: 35 MB.** CI prints APK/AAB sizes in the job summary and fails the job if
  the release AAB or release APK is over 35 MB. Check the numbers in the summary on every
  PR; if a change pushes us near the limit, trim before adding.
- minSdk is 26. Don't raise it casually. `applicationId` (`ng.transporter.app`) is a
  placeholder and cannot change after the first Play upload.

## Tests — rules for every change

Full plan and backlog: `TESTING.md`. The short version:

- Every new or changed screen gets an `XScreenTest` (Robolectric + Compose UI) covering
  every state, every visible section, every button (enabled / disabled / loading / click
  effect), every input rule, and navigation callbacks.
- Every ViewModel gets an `XViewModelTest` covering initial load, every action, success
  and failure paths, and realtime events through `FakeRealtime`.
- Use the fakes in `testing/Fakes.kt`. Never touch the real network in JVM tests
  (MockWebServer is only for network-layer tests). No `Thread.sleep`; drive coroutines
  with `StandardTestDispatcher` + `advanceUntilIdle()` / `runCurrent()` / `advanceTimeBy()`.
- Robolectric API level is set once in `app/src/test/resources/robolectric.properties`
  (34). Compose tests are annotated `@GraphicsMode(GraphicsMode.Mode.NATIVE)`.
- Everything must run on the JVM on GitHub's `ubuntu-latest` runner. `androidTest` is a
  tiny smoke set for the labelled emulator workflow; `assembleDebugAndroidTest` must keep
  compiling on every push.
- Name tests as behaviour: `clickingCancel_callsApiAndReloads`,
  `showsError_whenRefreshFails`.
