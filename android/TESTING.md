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

**Splash + onboarding flow** (rebuilt against the planned-trips API and the designs)
- `onboarding/ValidationTest` (9) — email, name, Nigerian phone normalisation, seats,
  first name, draft reset, route mapping, countdown format, intro-seen prefs store.
- `onboarding/SplashViewModelTest` (5) — routing for signed-out first run / returning,
  rider, driver; minimum show time.
- `onboarding/IntroViewModelTest` (10) — slides, role required on slide 2, role stored
  + intro marked seen on Get started, back navigation, page clamping, pager page sync
  (`onPageChanged`), Skip (defaults to rider / keeps a chosen role).
- `onboarding/CreateAccountViewModelTest` (7) — privacy version fetch, validation,
  trimming, OTP request success/failure, draft capture, prefill.
- `onboarding/CodeViewModelTest` (14) — 1:00 resend countdown, digit filter, signup rider
  and driver routes, passkey-offer skip when a passkey exists, login routes by role,
  wrong-code copy (401), network failure, stale-consent retry, resend success/before-time/failure.
- `onboarding/PrivacyViewModelTest` (2) — privacy notice load, failure + retry.
- `onboarding/LoginViewModelTest` (9) — passkey sign-in rider/driver/cancel/no-passkey/
  network failure, email-code validation + success/failure.
- `auth/PasskeyErrorsTest` (5) — Credential Manager provider/unsupported/interrupted/unknown
  failures translate to friendly messages that offer the email code.
- `onboarding/PasskeyOfferViewModelTest` (6) — Not now (also cancels a stuck system sheet),
  add success, user backs out,
  failure then Not now, destination mapping.
- `onboarding/DriverIdViewModelTest` (12) — consent doc load, agree → record consent →
  start NIN → open URL → waiting, failure, check status approved/submitted/rejected
  + note/failure, resume re-check, try again.
- `onboarding/YourCarViewModelTest` (5) — plate uppercase, seats digits, validation,
  apply + refresh success, failure, invalid no-op.
- `onboarding/OnboardingEntryScreensTest` (18) — Compose UI tests for Splash, Intro
  (§3.4 pager: all 3 slides, role gate, back, login link, Skip, reduced-motion path),
  Create account (sections, links,
  validation, send, error, driver 1/4), Privacy, Login (passkey, email code, error),
  Passkey offer (add, Not now, failure), Done Rider, Done Driver.
- `onboarding/OnboardingAuthScreensTest` (4) — Code screen sections, enable at 6 digits,
  signup rider/driver routes, wrong-code error, login mode hides progress.
- `onboarding/DriverOnboardingScreensTest` (9) — ID check intro + Do it later, full
  consent → browser → approved flow, cancel consent, rejected note + retry, Your car
  sections + apply, error.

**Rider dashboard (planned-trips home)**
- `model/PlannedTripsTest` (6) — date badge weekday/day, ride row day/time and month
  heading, `formatTripDay`, driver vehicle string, booking `isUpcoming` rules,
  status labels.
- `model/PlacesTest` (3) — place subtitle (kind prefix, area + state, blanks and the
  name skipped), `SearchResult.instantApproval` only for `auto`.
- `model/RoutingTest` (5) — `formatDuration` (minutes/hours, under a minute),
  `formatDistance` (m → km, one decimal), highway stand label (highway + ref, no
  duplicates), stand coordinates, `RouteResponse` JSON decoding (snake_case, stands).
- `rider/DashboardViewModelTest` (11) — load name/role + soonest upcoming booking (skips
  completed/cancelled), no bookings leaves the Search card empty, driver role flag, load
  failure, chooseLocation trims and enables search only with From and To, date window
  (today..today+29 only), date labels, seats 1..4, swap (labels and coordinates), sign
  out, searchQuery carries the picked coordinates.
- `rider/DashboardScreenTest` (16) — Search card default with 3-tab nav, steering
  wheel: non-driver tooltip (create a driver account in Profile) vs driver switch, To is
  disabled until From has a location, From/To call onPickLocation with the current origin,
  Search trips disabled until From and To are set then calls onSearch with a TripSearch
  (from/to/date/seats + coordinates), Seats popup stepper (−/+ with bounds,
  closes on re-tap), Date popup calendar (selecting a date updates the field and closes),
  both popups leave the card layout untouched, swap (rotating button), next-trip card,
  All trips → Trips tab, My rides tab (month headings, route, price, status; Become a
  driver for non-drivers only), tabs, empty trips + Find a trip, Driving banner →
  onDrive, sign out.
- `rider/CalendarTest` (3) — Sunday-first month cells, months touching the 30-day
  window (25 Dec → Dec + Jan; 1 Dec → Dec only; 31 Jan → Jan + Feb + Mar), window bounds.
- `rider/CalendarPanelTest` (4) — first month disables days before today (prev arrow
  disabled), next month shows only days up to the window end (next arrow disabled),
  paging back, nothing picked before a tap.
- `rider/LocationSearchViewModelTest` (23) — starts in its field with nothing listed,
  up to two distinct recent pickups from bookings, <2 characters does not search,
  debounce + rider lat/lng passed to the API, new query cancels the old one, failure
  message + retry, clearQuery cancels the pending search, choosing From switches to To
  and clears the query, choosing To with an origin enters route preview and finish()
  reports both with coordinates, starting from To without an origin finishes straight
  away, origin arg shown, editField from preview restarts From or To, Current location
  without a fix shows a hint, the fix is reverse-geocoded automatically into the
  current place and cached, a cached place shows before a fix and is revalidated when
  the fix arrives, reverse failure keeps the cache, tapping a cached/current place
  picks it without another call (From flow and To/route-preview flow), route fetched
  for the preview with both coordinate pairs (loading, then result), skipped when the
  origin has no coordinates, route failure keeps the preview, editing a field cancels
  the pending route.
- `rider/LocationSearchScreenTest` (19) — map pane slides in with Current location and
  two recent pickups until tapped, tapping it opens "Your route", a quick recent place
  as From moves on to "Where to?", the fix resolves the Current location row to the
  actual place automatically (tap it to move on), a cached current place shows without
  a fix and picks without calling reverse, Current location shows a hint without a fix,
  skeletons while the gated search runs, From → "Where to?" → To → route preview
  (From/To inputs, drive time + highway stands once the route loads, skeleton while it
  loads, no swap button, not finished yet) → Confirm Trip finishes with both places and
  coordinates, starting from To with/without an origin (preview vs immediate), preview
  edit To/From and the back arrow return to "Your route", Back on the map and Close on
  Your route call onBack, Show map collapses, Clear search empties the field, error +
  Try again, empty result.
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
- [ ] "Drive with us" (rider side → onboarding) and "Switch to riding" (driver side →
      passenger side) navigation.
- [ ] Token expiry during use: request refreshes transparently; hard failure returns to
      sign-in without crashing.

### Auth
- [ ] Passkey sign-in: success, user cancels, no passkey on device, network error.
- [ ] Email sign-in: email validation, send code, resend, change email, 6-digit filter,
      verify success, wrong/expired code, network error.
- [ ] Offer to add a passkey: add success, skip, failure.
- [ ] Sign out (clears session, stops realtime).

### Passenger (after design review)
- [ ] Search trips: from/to/date inputs, results list, empty state, error state, tap result.
- [ ] Trip detail: stops, seat picker, price per seat, driver card, book button
      enabled/disabled.
- [ ] Booking: request pending, approve → pay instructions (account number, exact
      amount, expiry countdown), payment confirmed event, released/expired/declined states.
- [ ] My bookings: list, statuses, boarding code shown only when mine, cancel + refund
      info, rate trip after completion.
- [ ] Live trip: status per stage, driver details, map + driver location updates,
      trip started / completed / cancelled events.
- [ ] Profile: edit name/phone, identity check (optional for passengers), consents.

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
