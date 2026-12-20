# Onboarding flow — locked spec

Scope: **splash → intro → create account / login → email code → passkey offer
→ role-specific ending.** The dashboard (home) is next, separately.

**Status:** implemented in the Android app (`ng.transporter.onboarding`), with
ViewModel and Compose screen tests. Visual values come from `DESIGN_CORE.md` /
`packages/tokens/tokens.json`.

## Locked decisions

1. **Splash = `01-splash.png`** (flat Trust Blue, centred mark + "THE
   TRANSPORTER"). One logo lockup; the clipped bottom wordmark was dropped.
2. **Auth = email OTP + passkeys.** No passwords, no Google sign-in, no
   "Forgot password". Returning users sign in with a passkey first (unlocked
   by fingerprint/face/screen lock); email code is the fallback and the way
   new users sign up.
3. **Sharing your trip is in** — "Share your trip live — Loved ones can
   follow along" stays on slide 3. The backend share link / public page is
   still to be built (not in `docs/api.md` yet); onboarding just describes it.
4. **Scope = onboarding only** for now; dashboard tomorrow.
5. Decisions taken from the open questions: driver path includes **Your car**
   + **Done, Driver!** (the backend only makes an account a driver on
   `POST /v1/driver/apply`); **Terms link dropped** (only the Privacy Notice
   exists in the backend); intro slide 1 uses the map illustration (`02`);
   **back arrows removed** once the account exists (Done, ID check, Your car).

### Passkey vs "fingerprint login" (for copy)

A **passkey** is a credential created by the server (WebAuthn) and kept by the
phone's credential provider (Google Password Manager, or a password manager /
security key). The phone asks for fingerprint / face / screen lock only to
unlock it. The server verifies a signature, and it can sync to the user's
other devices through their provider. "Enable fingerprint to log in" is a
different, device-local feature (wrap a stored token in Android Keystore
behind `BiometricPrompt`); it doesn't work on a new phone. UI copy therefore
says **"Sign in with passkey"** and explains it with "uses your fingerprint,
face or screen lock".

Passkeys need the real https domain + `deploy/assetlinks.json`; on local dev
the system sheet may be unavailable, so the email-code path is always shown.

## Exports in use (`docs/design/`)

| File | Screen |
|---|---|
| `01-splash.png` | Splash |
| `02-intro-share-journey.png` | Intro slide 1 — "Share the Journey" |
| `03-intro-role-choice.png` | Intro slide 2 — "How do you want to use the app?" |
| `04-intro-trust.png` | Intro slide 3 — "Travel with people you can Trust" |
| `05-create-account.png` | Create account (step 1) |
| `06-check-email.png` | Check your email (step 2) |
| `07-otp-states.png` | OTP cells: empty / typing / filled / error |
| `08-done-rider.png` | Done, Rider! (step 3/3) |
| `09-driver-id-check.png` | One Step Before You Drive (driver step 3/4) |
| `10-login-legacy.png` | Old "Welcome Back" with password/Google — **keep only as a layout reference**; the app implements the redrawn passkey + email-code layout below |
| `11-nav-floating-pill.png` | Bottom nav (dashboard, not in this round) |
| `12-dashboard-home-boarding-pass.png` | Dashboard home variant B (dashboard, not in this round) |

Duplicates and superseded iterations were removed (they stay in git history).
`10-login-legacy.png` still needs a redraw in Figma to match the shipped
passkey-first login.

## Screens (as shipped)

| # | Screen | Reference | What it does |
|---|---|---|---|
| 01 | Splash | `01-splash.png` | Blue screen, mark + wordmark, ≥ 0.8 s while the session loads. Signed in → home by role; signed out + intro unseen → intro; signed out + intro seen → Login. |
| 02 | Intro 1 | `02-intro-share-journey.png` | Horizontal scroll-snapped pager (root `DESIGN.md` §3.4): map illustration, "Share the Journey", segmented progress bar pinned to the top, Skip (top-right), Continue, "Already have an account? Login". Swipe or Continue moves one step (slow/standard, outgoing 20% parallax); content staggers in once per step; reduced motion snaps instantly. Copy "empty seats" fixed. |
| 03 | Intro 2 — role | `03-intro-role-choice.png` | "I need a ride" / "I'm driving" (with "ID Check" badge). Starts unselected; Continue disabled until a pick. Copy: "Pick one for now. You can change this later." Back arrow returns to slide 1. |
| 04 | Intro 3 | `04-intro-trust.png` | Three cards: "Verified ID — Drivers confirm their NIN with a selfie", "Share your trip live — Loved ones can follow along", "Rated after every trip — Drivers and riders rate each other". Get started → Create account (marks intro seen, stores role). |
| 05 | Create account | `05-create-account.png` | Full name, Email address ("We'll send your code here"), Phone number (+234), "By continuing, you agree to our Privacy Policy." (opens Privacy screen). No password, no Google. Continue enabled only when name/email/phone are valid (0803… or +234…). For drivers the counter is 1/4, for riders 1/3. |
| 06 | Check your email | `06-check-email.png`, `07-otp-states.png` | 6 cells (digits visible), Resend countdown 1:00 matching the backend's 1/minute limit, "Wrong email address? Change it" → back, "Verify your Email" disabled under 6 digits. Wrong code (401): red cells + "Incorrect code, please check and try again." On success: saves session, PATCHes name/phone, records privacy consent with the version shown; then passkey offer or the next step. |
| 07 | Passkey offer (new) | — | "Sign in faster next time" → Add passkey (primary) / Not now (secondary button). Shown only when the account has no passkey (`GET /v1/auth/passkeys` empty) — after signup and after login by email code. The system passkey call is bounded by 30s and every Credential Manager failure maps to a friendly message that offers the email code; Not now is disabled while the system sheet is open and both buttons return when the call fails or times out. |
| 08 | Done, Rider! | `08-done-rider.png` | 3/3, "You are all set, {first name}. Find a seat on a trip someone is already taking.", "Find a trip" → rider home. No back arrow. |
| 09 | One Step Before You Drive | `09-driver-id-check.png` | 3/4 in signup (1/2 when an existing rider starts driver setup from the dashboard). "Verify my ID" fetches and shows the identity-check consent text; "Agree and continue" records consent and opens the hosted NIN/selfie URL in the browser; the screen waits with "Check status" (also re-checks when the app resumes) → approved ("ID verified" → Continue), rejected (reviewer note + Try again), or still pending. "Do it later" skips (continues to Your car 4/4 in signup; returns to the dashboard in the 2-step setup flow). |
| 10 | Your car (new) | — | 4/4. Vehicle make, Model, Colour, Plate number (uppercased), Passenger seats (default 4, 1–14). Continue → `POST /v1/driver/apply` then session refresh (role becomes driver) → Done, Driver!. |
| 11 | Done, Driver! (new) | — | 4/4, "Done, Driver!", "You're ready to post your first trip.", Continue → driver home. |
| 00 | Login (returning) | redraw of `10-login-legacy.png` | "Welcome Back / Sign in to continue". Primary **Sign in with passkey**; or; Email address; **Email me a code** → step 06 in login mode (no step bars, no Done screen, straight home by role). "New here? Create an account" → intro at the role slide. |

Note: licence and vehicle document uploads are still required before a driver
can publish; those belong with the driver dashboard (next round), not
onboarding.

## Flow map

```
Splash (01)
 ├─ signed in ─────────────────────────────► home (dashboard, next)
 ├─ signed out, intro seen ────────────────► Login
 │     ├─ passkey ─────────────────────────► home (by role)
 │     └─ email me a code ─► Check email ──► verify ─► [Passkey offer] ─► home (by role)
 └─ first launch ─► Intro 1 (02) ─► Intro 2 role (03) ─► Intro 3 (04) ─► Get started
        ├─ "I need a ride" ─► Create account (05) ─► Check email (06) ─► [Passkey offer]
        │                                                    └─► Done, Rider! (08) ─► Find a trip
        └─ "I'm driving" ───► Create account (05) ─► Check email (06) ─► [Passkey offer]
                                                             └─► ID check (09) ─► Your car ─► Done, Driver! ─► driver home
```

## Backend contract (from `docs/api.md`)

| Step | Call |
|---|---|
| Create account → Continue | `POST /v1/auth/otp/request {email}` (max 1 code/minute) |
| Check email → Verify | `POST /v1/auth/otp/verify {email, code}` → session (`role = rider`; 401 = wrong/expired code; creates the account if new) |
| After first verify | `PATCH /v1/me {full_name, phone}` (phone `+234` + 10 digits) |
| Consent | `GET /v1/legal/privacy_notice` (public) + `POST /v1/me/consents {document:"privacy_notice", version}` — retry once with the latest version on 409 |
| Passkey offer | `GET /v1/auth/passkeys` → if empty: `POST /v1/auth/passkeys/register/begin`, Credential Manager, `.../register/finish?name=` |
| Login passkey | `POST /v1/auth/passkeys/login/begin` → Credential Manager → `.../login/finish?ceremony_id=` |
| Verify my ID | `GET /v1/legal/identity_check` → `POST /v1/me/consents {document:"identity_check", version}` → `POST /v1/verification/nin/start` → open `url` → `GET /v1/verification` (latest `nin` check: `submitted` / `approved` / `rejected` + `note`) |
| Your car | `POST /v1/driver/apply {vehicle_make, vehicle_model, vehicle_color, plate_number, seats}` → `POST /v1/auth/refresh` |

Errors use the app's standard mapping (`Throwable.userMessage()`), shown
inline.

## Copy deck (as shipped)

- Splash: `THE TRANSPORTER`
- Intro 1: "Share the Journey" / "Find a ride going your way across Nigeria, or fill your empty seats and split the cost" / Continue / Already have an account? Login
- Intro 2: "How do you want to use the app?" / "Pick one for now. You can change this later." / I need a ride — "Find a trip and book a seat" / I'm driving — "Post trips you're already taking" + badge "ID Check"
- Intro 3: "Travel with people you can Trust" / Verified ID — "Drivers confirm their NIN with a selfie" / Share your trip live — "Loved ones can follow along" / Rated after every trip — "Drivers and riders rate each other" / Get started
- Intro Skip (top-right on every slide): skips the remaining slides straight to Create account (rider role unless one was already picked)
- Create account: "Create Your Account" / "It takes a minute. We'll email you a code to confirm it's you." / Full name, Email address, Phone number (+234), "We'll send your code here" / "By continuing, you agree to our Privacy Policy." / Continue / Already have an account? Login
- Check email: "Check Your Email" / "Enter the 6-digit code we sent to {email}" / "Didn't receive the email? Check your spam folder" / "Resend code in 1:00" / "Wrong email address? Change it" / Verify your Email / "Incorrect code, please check and try again."
- Passkey offer: "Sign in faster next time" / "Use your fingerprint, face or screen lock with a passkey. No code to wait for." / Add passkey / Not now
- Done, Rider: "Done, Rider!" / "You are all set, {first name}. Find a seat on a trip someone is already taking." / Find a trip
- ID check: "One Step Before You Drive" / "We check every driver's ID before their first trip. Have your NIN ready. You'll also take a quick selfie." / Verify my ID / Do it later. Waiting: "Check your ID in the browser" / "We opened a secure page for your NIN and selfie. Come back here when you're done." / Check status. Approved: "ID verified" / Continue. Rejected: "We couldn't verify your ID" + reviewer note / Try again.
- Your car: "Tell us about your car" / Vehicle make, Model, Colour, Plate number, Passenger seats / Continue
- Done, Driver: "Done, Driver!" / "You're ready to post your first trip." / Continue
- Login: "Welcome Back" / "Sign in to continue" / Sign in with passkey / or / Email address / Email me a code / New here? Create an account

## Art

The logo mark, illustrations, icons and check circles are hand-built Compose
vector drawings (`ui/OnboardingArt.kt`) following the exports and the tokens.
If you want pixel-perfect artwork, export the vectors/SVGs from Figma and they
can replace the drawings without touching layout.

## Remaining Figma work for this flow

- [ ] Redraw Login in Figma (passkey-first, no password/Google) — optionally rename `10-login-legacy.png`.
- [ ] Add frames for the new screens: Passkey offer, Your car, Done, Driver!, and the ID-check states (waiting, rejected + note, approved) so the design file matches what ships.
- [ ] Apply `DESIGN_CORE.md` variables/styles (color/primary, type/heading, space/screen, radius/pill, gradient/brand...) so exports and code stay in sync.
- [ ] Export the logo / illustrations as vectors if pixel-perfect fidelity is wanted.
