# Design review — mobile app exports

Reviewed 2026-12-19 from the 23 PNG exports in `docs/design/`. Only what was
exported is judged here; states or screens that weren't exported are treated as
missing.

> **Decisions locked (see `ONBOARDING_FLOW.md`):** splash = `iPhone 16 - 12`
> (now `01-splash.png`); auth = email OTP + passkeys (no
> password/Google/forgot-password); sharing your trip is in (backend share
> link still to build); current scope = onboarding flow only. Visual values
> live in `DESIGN_CORE.md` / `packages/tokens/tokens.json`.
>
> **Files:** duplicates and superseded iterations were removed and the kept
> exports renamed in flow order (`01-splash.png` … `12-dashboard-home-boarding-pass.png`).
> Filenames mentioned below are the original export names; see
> `ONBOARDING_FLOW.md` for the current set and git history for the removed ones.

## 1. What the exports cover

| Export | Screen |
|---|---|
| `iPhone 16 - 12.png` | Splash — blue background (iteration A) |
| `iPhone 16 - 13.png` | Splash — white background (iteration B) |
| `iPhone 16 - 8.png`, `- 11.png` | Intro slide 1 "Share the Journey" (two illustration versions) |
| `iPhone 16 - 9.png`, `- 14.png` | Intro slide 2 "How do you want to use the app?" (list vs cards) |
| `iPhone 16 - 10.png`, `- 15.png` | Intro slide 3 "Travel with people you can Trust" (two versions) |
| `iPhone 16 - 5.png`, `- 18.png` | "Create Your Account" — two conflicting variants |
| `iPhone 16 - 6.png` | "Welcome Back" login |
| `iPhone 16 - 19.png` | "Check Your Email" — 6-digit code entry, step 2/3 |
| `Frame 159.png` | OTP cell states (empty, typing, filled, masked, error) |
| `iPhone 16 - 17.png` | "Done, Rider!" — step 3/3, after signup for passengers |
| `iPhone 16 - 22.png`, `- 23.png` | "One Step Before You Drive" — driver NIN + selfie intro (two layouts) |
| `transporter-home-A-blue-header 2.png` | Passenger home, variant A (blue header, From/To fields, date/seats, Search trips) |
| `transporter-home-B-boarding-pass 4.png` | Passenger home, variant B (search bar, boarding-pass "next trip" card) |
| `Frame 74.png` | Floating pill bottom nav (Home/Trips/Profile icons + blue "+" FAB) |
| `Frame 164.png` | Plain bottom tab bar with labels (Home/Trips/Profile) |
| `Home screen.png`, `Login and Registration screens including iterations.png`, `Onboarding Screens including iterations.png` | **Broken exports** — 7182×218 flat grey strips, no content. Re-export or delete. |

## 2. Conflicts to resolve before building

1. **Passwords + Google sign-in are not what the backend does.**
   `iPhone 16 - 5`, `- 6` and `- 18` show password fields, "Signup/Continue with
   Google" and "Forgot Password?". The backend (`docs/api.md`) only has email
   OTP codes and passkeys (WebAuthn) — no passwords, no Google, no password
   reset. `- 18` even says "We'll email you a code to confirm it's you" and then
   also asks for a password. Passkeys (the app's one-tap sign-in) don't appear
   anywhere.
   *Suggestion:* Create account → Full name, Email, Phone → "Send code" → 6-digit
   code screen → "Add a passkey for one-tap sign-in next time?" (add / not now).
   Login → "Sign in with passkey" primary + email code fallback. Drop
   password/Google/Forgot password unless the backend is changing (that's real
   auth work).
2. **Legal links don't match backend documents.** `- 18` links "Terms and Privacy
   Policy". Backend has `privacy_notice` and `identity_check`; there is no Terms
   document. Consent to privacy is gated by the API (`403 consent_required`), and
   no design shows a consent step. Need the Terms text + an endpoint (or drop
   the link) and a consent screen/step.
3. **"Verified phone number and ID"** (slides 3) — the backend verifies **email**
   (OTP), not phone, plus NIN for identity. Reword to "Verified email and ID" or
   add phone (SMS) verification, which is new backend + cost.
4. **"Share your trip live — loved ones can follow along"** (slides 3) — there is
   no share feature in the API. Live location goes only to confirmed passengers
   (`trip.location`). Either design a public share link (backend + web page work)
   or remove the claim.
5. **Role choice vs driver checks.** "Pick one for now. You can switch anytime."
   (slide 2) + "Do it later" (driver ID intro) vs the backend: an account is a
   rider until it applies as a driver; a driver can still book seats. Publishing
   requires **NIN + licence + vehicle** checks approved — the design only has the
   NIN/selfie step. Missing: vehicle details form (make, model, colour, plate,
   seats), licence upload, vehicle photos + insurance/ownership upload, and the
   pending / approved / rejected / suspended states. Clarify that "Do it later"
   leaves the driver in a pending state and blocks publishing (with a prompt)
   until checks finish.
6. **Search fields don't match the API.** Variant A has "From: Current location"
   and free-text "To" + Date + Seats. Backend search is by fixed pickup points or
   cities: `GET /v1/trips/search?from_city=&to_city=&date=` (or point ids), and
   seats are chosen at booking, not in search. Decide: make From/To pickup-point
   or city pickers (matches today's backend), or add geocoding/route search.
7. **"Popular routes"** with "18 trips this week" and a fare — no endpoint
   provides this. Needs an API (e.g. popular routes with weekly count and from
   price) or hand-curated static data for launch.
8. **Notification bell** — no notifications API or history; WebSocket events are
   not stored. Add a notifications screen + endpoint, or drop the bell for v1.
9. **"+" FAB** — what does it do on the passenger home? Posting a trip is a
   driver action. Define it per role (hidden for riders? switches to driver?) or
   remove it from the passenger side. Also the floating pill **overlaps content**
   in both home exports ("Popular routes" rows are covered) — add bottom
   padding/inset in the layout spec.
10. **Two bottom-nav treatments** (`Frame 74` floating pill without labels vs
    `Frame 164` plain bar with labels). Pick one; define selected states for
    Trips and Profile; neither tab has a screen designed.

## 3. Missing screens (large gaps)

Nothing exists yet for the actual trip flows. By area, with the backend feature
each maps to:

**Passenger**
- Search results list (loading, empty, error, filters).
- Trip detail: stops, board/alight choice, seats left, price per seat, driver
  card, "Request seat".
- Booking request → pending approval state.
- **Pay by bank transfer** instructions: account number, bank, exact amount,
  expiry countdown, "I've sent it" (the core of the payment flow — completely
  missing).
- Booking statuses: approved/awaiting payment, confirmed, declined, released
  (unpaid), expired, cancelled, completed.
- Bookings/trips list (Trips tab) with statuses; booking detail.
- **Boarding code** display (4 digits, shown only to the passenger) — natural
  fit is the boarding-pass card.
- Live trip: map, driver location, started/completed/cancelled updates.
- Cancel booking + refund information; no-show alert (loud, still can board).
- Rate trip after completion.
- Profile tab: edit name/phone, optional ID verification + badge, consents,
  bank account for refunds (bank list, account number, name-mismatch error),
  passkeys management, sign out.

**Driver**
- Apply form (vehicle details), licence upload, vehicle document uploads
  (front/back/side/interior, insurance, ownership proof).
- Verification status: pending, rejected with reviewer note, suspended.
- Publish trip: departure date/time, seats, contribution per seat, ordered stops
  with minutes, notes; validation.
- My trips (upcoming, on the road, completed, cancelled).
- Requests on a trip: approve / decline; seats confirmed.
- Running a trip: start (2 h window), boarding code entry (wrong code, lock
  after 5), report no-show (with the why-it-failed messages), complete trip
  (warning about unboarded passengers), cancel trip.
- Earnings/payouts: transfers status, "add bank details to receive it".
- Driver side of rating.

**System / shared**
- Notifications screen (if the bell stays).
- Permission prompts (location for driving, notifications).
- Loading, empty, offline, error states; offline banner.
- Terms / Privacy / Identity-check consent screens.
- Returning-user login (OTP code step, passkey prompt), role switch.
- Assets: logo (vector), icons, illustrations; component states for inputs,
  buttons, chips, status badges.

## 4. Iterations and copy issues

**Pick one of each duplicate:**
- Slide 1: `- 8` (map) vs `- 11` (car)
- Slide 2: `- 9` (vertical list) vs `- 14` (two cards)
- Slide 3: `- 10` (three cards) vs `- 15` (sign board)
- Splash: `- 12` (blue) vs `- 13` (white)
- Signup: `- 5` (Google + confirm password) vs `- 18` (3-step with phone + terms)
- Driver ID intro: `- 22` (top-left heading) vs `- 23` (centred)
- Home: variant A vs variant B
- Nav: `Frame 74` vs `Frame 164`

**Copy fixes:**
- "emptyseats" → "empty seats" (slides 1 and 3, every version).
- Splash `- 12`: bottom wordmark is clipped to "RANSPORTER" — fix alignment.
- "You are all set Tunde." → "You are all set, Tunde."
- "Verified phone and ID" vs "Verified phone number and ID" — align (and fix the
  claim, see 2.3).
- "Signup" button vs "Create Your Account" — standardise wording and caps.
- File names (`iPhone 16 - 5`, etc.) don't describe screens; rename exports by
  flow step, and share the Figma link so spacing/tokens/states can be read
  directly.

## 5. Suggested order to iterate in Figma

1. **Auth**: lock OTP + passkey (create account, login, code, passkey offer,
   errors).
2. **Navigation**: one bottom nav + FAB behaviour; design Trips and Profile tabs.
3. **Passenger money path end-to-end**: search → results → trip detail → request
   → approved/pay-by-transfer → confirmed → boarding code → live trip → rate.
4. **Driver path**: apply → verify all three checks → publish → requests →
   running trip (board / no-show / complete / cancel).
5. **States**: loading, empty, error, offline, permissions, status chips.
6. **Clean-up**: fix the three grey strip exports, pick one iteration per
   screen, send the Figma link + tokens.
