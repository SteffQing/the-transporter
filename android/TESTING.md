# Android test plan

Goal: every screen state, every section and every button click is verified
automatically, on every push, without needing Android Studio or a phone.

Decided so far:
- Tests run on the JVM on GitHub's `ubuntu-latest` runners (Robolectric + Compose UI
  tests). No emulator in the per-push gate.
- A small instrumented smoke suite also exists. It runs on an emulator on GitHub
  `ubuntu-latest` only when a PR has the `emulator` label, or when the workflow is
  started by hand.
- Test effort goes first into what survives the planned-trips rebuild (foundations),
  then each rebuilt screen gets its tests alongside its implementation.
- Distribution is Play (.aab) + CI APKs, so release size is guarded by the release
  build + size report in CI.

## 1. Layers

| Layer | What it proves | Tools | Where |
|---|---|---|---|
| Unit | Models, formatting, JSON names, event parsing, error messages | JUnit4 | `app/src/test/.../model`, `network` |
| Network | Request shape, auth header, token refresh + retry, session persistence | MockWebServer, in-memory DataStore file, temporary file | `app/src/test/.../network` |
| ViewModel | Initial load, every action, success/failure, loading/error flags, realtime events, one-off navigation events | `kotlinx-coroutines-test`, `FakeTransporterApi`, `InMemorySessionStore`, `FakeRealtime`, `FakePasskeys` | `app/src/test/.../{auth,rider,driver}` |
| Component / UI | Every section renders, every button click does the right thing, disabled/loading states, input filtering, visible errors, navigation callbacks | Compose `ui-test-junit4` under Robolectric, `@GraphicsMode(NATIVE)` | `app/src/test/.../ui`, `app/src/test/.../<feature>` |
| Emulator smoke | Real Android runtime: launch, MapLibre rendering, GPS foreground service, Credential Manager / passkeys | `androidTest` + Compose test rule, API 30 emulator | `app/src/androidTest/` |
| Build & size | Release AAB/APK build with R8 + shrinking; artifact sizes printed to the job summary | Gradle on CI | `.github/workflows/ci.yml` |

### What is already written

294 JVM tests + 2 emulator smoke tests:

**Foundations**
- `model/ModelsTest` — money formatting, trip status rules, JSON decoding (snake_case,
  nested driver/location, unknown fields ignored).
- `network/NetworkUtilsTest` — every branch of `Throwable.userMessage()`.
- `network/RealtimeParsingTest` — every WebSocket event type, unknown/malformed input.
- `network/SessionStoreDataStoreTest` — save / read back / replace / clear on the real
  DataStore implementation.
- `network/AuthInterceptorsTest` — Bearer header (signed in/out), 401 → refresh → retry
  → new session saved, refresh failure → session cleared and call fails.
- `network/TransporterApiTest` — request method/path/JSON body and response decoding for
  representative endpoints.
- `ui/ComponentsTest` — every shared component and button state.
- `ui/ScreenBackgroundRuleTest` (1) — every `*Screen.kt` uses `ScreenColumn` or
  `fillMaxSize().background(TColor.…)` on its root, so route transitions can never
  double-expose two screens.

**First launch and sign-in**
- `onboarding/*ViewModelTest`: where the splash goes and that it never waits, the intro's one
  question, form problems only after trying, the sixth digit sending the code once, consent
  retries, passkeys, the ID check, seat limits per vehicle type and the older-server fallback.
- `onboarding/OnboardingEntryScreensTest`, `OnboardingAuthScreensTest`,
  `DriverOnboardingScreensTest`: every state and button of those screens, with reduced motion.

**Rider dashboard (planned-trips home)**
- `model/PlannedTripsTest` (6) — date badge weekday/day, ride row day/time and month
  heading, `formatTripDay`, driver vehicle string, booking `isUpcoming` rules,
  status labels.
- `model/PlacesTest` (3) — place subtitle (kind prefix, area + state, blanks and the
  name skipped), `SearchResult.instantApproval` only for `auto`.
- `model/RoutingTest` (5) — `formatDuration` (minutes/hours, under a minute),
  `formatDistance` (m → km, one decimal), highway stand label (highway + ref, no
  duplicates), stand coordinates, `RouteResponse` JSON decoding (snake_case, stands).
- `rider/DashboardViewModelTest` (18) — load, next booking, places, dates, seats, swap,
  trips near you, sign out; driver requests from every trip and their live refresh, offered
  seats.
- `rider/DashboardScreenTest` (15) — scene and Ride/Drive switch, form, calendar and seats
  sheets, Find my ride, ticket, trips near you in every state, tabs, sign out.
- `rider/MyTripsTest` (16) — My rides and My drives: order, labels, detail sheets, refund only
  after a no-show, no earnings, book or publish again, loading, empty and error states.
- `rider/DriverHomeTest` (14) — Upcoming Trip note (peel off, swipe, stick back, Manage,
  Start trip, refusal, Continue), publish form, location off, requests in every state,
  non-drivers.
- `driver/DriverTripScreenTest` (11) and `DriverTripViewModelTest` (11) — next pick-up,
  boarding codes (right, wrong, locked), no-shows, ending with and without riders left,
  location off, load failure, not started, cancelled, live refresh.
- `rider/SearchResultsScreenTest` (11) and `SearchResultsViewModelTest` (9) — rides,
  sorting, pick-up distance, next day, loading, empty and error states.
- `rider/LocationSearchViewModelTest`, `LocationSearchScreenTest`: the four steps, numbered pins,
  recent places, where they are now, the same place refused, moving the map under a pin, offline,
  location off, back at every step. `ui/LivingMapTest` covers pins standing apart.
- `rider/SearchResultsViewModelTest` (4) — loads with from/to/date/seats + picked
  coordinates, omits coordinates when absent, failure message, retry.
- `rider/SearchResultsScreenTest` (5) — skeleton cards then trip cards (time window,
  driver · seats left, price, Instant approval badge only on auto), back and close call
  onBack, error + Try again, empty state + Change search.

**Older dashboard screens (placeholders until the dashboard rebuild)**
- `rider/HomeViewModelTest` (14), `rider/TripViewModelTest` (7),
  `driver/DriverHomeViewModelTest` (10), `driver/DriverTripViewModelTest` (8).

**Emulator smoke**
- `androidTest/AppSmokeTest` — fresh launch: splash → intro slide 1 shown.
- `androidTest/MapRenderSmokeTest` — mounts the native MapLibre view and waits for the OpenFreeMap style to load; fails if the map stays blank.

Not written yet: Compose UI tests for the **old** placeholder dashboard composables
(`HomeScreen`, `driver/*Screen`); they are replaced in the dashboard rebuild (their
ViewModels are covered above).

## 2. Definition of done for a screen

A screen counts as tested when its `XScreenTest` covers:

1. **Every state** the screen can be in: loading, empty, loaded, error, submitting.
2. **Every section** on the screen: each heading, card, list item, summary row, badge,
   map slot, helper text — asserted by the text a user actually sees.
3. **Every button / tappable item**:
   - clicking it calls the ViewModel action or navigation callback exactly once;
   - it is disabled when the design says so, and enabled otherwise;
   - loading state shows progress and cannot be clicked again.
4. **Every input**: typing, filtering (e.g. digits only, max length), validation
   messages, keyboard type/format where relevant.
5. **Navigation**: every callback (`onDone`, `onTripStarted`, sign-in success, role
   routing) is invoked with the right argument; nothing fires when it shouldn't.
6. **Errors**: every error message from the ViewModel is displayed and cleared as
   expected.
7. **Realtime**: events that change the screen (trip updated, location, offer,
   offer expired, …) update or trigger reload of the visible state.

Its `XViewModelTest` covers every public action, its success and failure path, the
loading/error flags, and every event it reacts to.

## 3. Backlog: planned-trips screens (to fill as screens are built from the designs)

Each item needs ViewModel tests + a screen test; mark emulator smoke only where the real
device matters (map, GPS, passkeys).

### App shell & session
- [ ] Launch states: session loading, signed out → sign-in, rider → rider home,
      driver → onboarding/driver home.
- [ ] Session cleared mid-session (refresh failure / sign out) → back to sign-in.
- [ ] Ride/Drive switch on Home, and Become a driver → onboarding.
- [ ] Token expiry during use: request refreshes transparently; hard failure returns to
      sign-in without crashing.

### Auth
- [ ] Passkey sign-in: success, user cancels, no passkey on device, network error.
- [ ] Email sign-in: email validation, send code, resend, change email, 6-digit filter,
      verify success, wrong/expired code, network error.
- [ ] Offer to add a passkey: add success, skip, failure.
- [ ] Sign out (clears session, stops realtime).

### Passenger (after design review)
- [ ] Trip detail: stops, seat picker, price per seat, driver card, book button
      enabled/disabled.
- [ ] Booking: request pending, approve → pay instructions (account number, exact
      amount, expiry countdown), payment confirmed event, released/expired/declined states.
- [ ] My bookings: list, statuses, boarding code shown only when mine, cancel + refund
      info, rate trip after completion.
- [ ] Live trip: status per stage, driver details, map + driver location updates,
      trip started / completed / cancelled events.
- [x] Profile (`ProfileTabTest`, `DashboardScreenTest`): header is the name only (no email or
      phone), verified badge after the name, CO₂ badge and its estimate sheet, driver status
      badge, photo sheet (choose, remove, progress, error), menu rows, Driving section for
      riders (Become a driver) and drivers (status line, vehicle, licence, papers, earnings).
- [x] Account pages (`AccountTest`, `SupportTest`, `EmailScreenTest`, `EmailViewModelTest`,
      `PhotoViewModelTest`): Your details (email shown, not edited), Payment (two rows),
      Settings (grouped list), Passkeys page, Email page (send code, confirm, wrong code,
      send again wait, different email), Support (WhatsApp and email, next-ride help, FAQ
      accordion), Safety (emergency card, ride group, help lines, tips accordion).
- [x] Driver account: `DashboardViewModelTest` (role rule, status, vehicle line, ID-verified
      shortcut to the car step), `YourCarViewModelTest` (prefill and re-submit to edit).
- [ ] Profile: identity check (optional for passengers), consents.

### Driver
- [ ] Apply / onboarding: vehicle form fields + validation, submit success/failure,
      pending / approved / suspended states, check-again.
- [ ] Verification: NIN (hosted or manual), licence, vehicle uploads — status, reject
      notes, retry.
- [ ] Publish trip: departure time, seats, contribution, stops (order, times), validation,
      publish success/failure.
- [ ] My trips: list by state, open a trip, requests list, approve/decline, seats
      confirmed.
- [ ] Running a trip: start (2 h window), boarding code entry (wrong code, 5-attempt
      lock, success), no-show report (10 min + 300 m check, errors, passenger still
      boards), complete (warning when unboarded passengers exist), cancel with refunds.
- [ ] Online/location: permission granted/denied, foreground service notification,
      battery optimisation hint.
- [ ] Bank account: choose bank, account number, name mismatch error, saved account.

### Cross-cutting
- [ ] Every server event in `docs/api.md` ("Realtime" table) parsed + handled by the
      screen that cares.
- [ ] Every endpoint in `docs/api.md` that the app calls has a request/response test.

## 4. Emulator smoke (limited)

Workflow: `.github/workflows/android-emulator.yml`. Trigger: add the `emulator` label to
a PR (or run the workflow by hand). API 30, `x86_64`, `default` image, GitHub
`ubuntu-latest` with KVM enabled.

Current smoke: fresh launch → first-run intro is shown; separately, a real MapLibre view must load its remote style on the emulator.
To add as screens land (kept tiny and stable, one flow per device-sensitive area):
- [ ] Map renders on the passenger home (MapLibre native library loads).
- [ ] Driver online starts the location foreground service and shows its notification.
- [ ] Passkey flow (needs the real https domain + assetlinks; likely manual-only).

What won't be smoke-tested on the emulator: fine-grained UI states — those belong to
the JVM Compose tests so they run on every push.

## 5. Build & size checks in CI

`ci.yml` → `android`:
1. `:app:testDebugUnitTest` (all JVM tests)
2. `:app:assembleDebugAndroidTest` (instrumented tests still compile)
3. `:app:assembleDebug` (debug APK)
4. `:app:bundleRelease` (Play AAB) + `:app:assembleRelease` (minified APK)
5. Writes an "Android build sizes" table to the job summary; uploads test reports, APKs
   and the AAB as workflow artifacts.
6. **35 MB size budget (decided):** fails the job if the release AAB or any release
   (per-ABI) APK is over 35 MB (35 × 1024 × 1024 bytes). Result is also written to the
   job summary. First measured sizes: AAB 21 MB; universal APK 48 MB, which is why
   release APKs are split per CPU architecture (`arm64-v8a`, `armeabi-v7a`).

Still to add:
- [ ] Guard that R8 + resource shrinking stay enabled in release.

## 6. Decisions and open questions

Decided: **35 MB** size budget for release AAB and APK (enforced in CI).

Open:
1. **Label name:** `emulator` is the PR label that triggers the emulator smoke. Happy
   with that name, or do you prefer something like `needs-device`?
2. **Visual checks:** do you want screenshot comparisons of screens (e.g. Roborazzi) or
   is behaviour + text assertions enough for now?
3. **Next screens:** splash + onboarding are built; the dashboard (home) is next.
