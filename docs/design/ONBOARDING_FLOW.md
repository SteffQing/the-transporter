# Onboarding flow — locked spec (iteration 1)

Scope for this round: **splash → intro → create account / login → email code
→ passkey offer → role-specific ending.** Everything after onboarding
("Find a trip", driver home, trips, payment) is out of scope here.

Visual values (colour, headers, sizes, radii, spacing) come from
`DESIGN_CORE.md` / `packages/tokens/tokens.json` — not repeated as hex in
this spec.

## Locked decisions

1. **Splash = `iPhone 16 - 12`** (flat Trust Blue background, centred logo +
   "THE TRANSPORTER"). Discard 13.
2. **Auth = email OTP + passkeys, as suggested.** No passwords, no Google
   sign-in, no "Forgot password". Returning users sign in with a passkey
   first (one tap, unlocked by fingerprint/face/screen lock); email code is
   the fallback and the way new users sign up.
3. **Scope = onboarding only for now.**

### Passkey vs "fingerprint login" (for copy)

A **passkey** is a credential created by the server (WebAuthn) and kept by the
phone's credential provider (Google Password Manager, or a password manager /
security key). The phone asks for fingerprint / face / screen lock only to
unlock it. Because the server verifies a signature, a stolen phone can't use
it without the lock, and it works across the user's devices if their provider
syncs it. "Enable fingerprint to log in" is a different, device-local feature
(wrap a stored token in Android Keystore behind `BiometricPrompt`); it does
not work on a new phone and isn't what the backend supports today. So in the
UI say **"Sign in with passkey"** and explain it with "uses your fingerprint,
face or screen lock" — don't call it "fingerprint login".

Passkeys need the real https domain + `deploy/assetlinks.json`
(see `deploy/README.md`); on local dev the system sheet may be unavailable,
so the email-code path must always be visible.

## Reference export per screen

| # | Screen | Use export | Changes before build |
|---|---|---|---|
| 01 | Splash | `iPhone 16 - 12` | Bottom wordmark is clipped to "RANSPORTER" — fix alignment or drop the bottom lockup (one logo is enough). No spinner. ~1s while session loads. |
| 02 | Intro 1 — "Share the Journey" | `iPhone 16 - 8` (recommended over 11) | Fix "emptyseats" → "empty seats". Primary "Continue", link "Already have an account? Login". |
| 03 | Intro 2 — role choice | `iPhone 16 - 9` (recommended over 14: full-width rows, readable, has the "ID Check" badge) | Start with **no option selected** and Continue disabled until one is picked (or default "I need a ride" — but explicit is safer). Copy: "Pick one for now. You can change this later." ("switch anytime" is only true for riding; driving needs checks). Explain "ID Check" means drivers verify their ID before their first trip. |
| 04 | Intro 3 — "Travel with people you can Trust" | `iPhone 16 - 10` (recommended over 15) | Rewrite the three cards to what the backend actually does:<br>• "Verified phone and ID / Drivers confirm NIN with a selfie" → **"Verified ID / Drivers confirm their NIN with a selfie"** (we verify email, not phone).<br>• "Share your trip live / Loved ones can follow along" → **"Pay after approval / Send the fare once the driver accepts your seat"** (no live-sharing feature exists).<br>• "Rated after every trip / Drivers and riders rate each other" ✓ keep.<br>Fix "emptyseats" → "empty seats". CTA "Get Started". |
| 05 | Create account (1/3) | `iPhone 16 - 18` (discard 5: Google + password + confirm password) | Fields: **Full name, Email address, Phone number (+234)**. Remove Password. "We'll send your code here" helper under email in `textMuted` (it isn't a link). Legal line: **"By continuing, you agree to our Privacy Policy."** — link opens `/v1/legal/privacy_notice`; drop "Terms" until a Terms document exists in the backend. Continue disabled until valid; back arrow returns to the role slide. |
| 06 | Check your email (2/3) | `iPhone 16 - 19` + states in `Frame 159` | Six OTP cells. Use the **digits** state (not masked dots). Error state from `Frame 159`: red cells + icon + "Incorrect code, please check and try again." Resend timer **1:00** (backend allows one code per minute; 0:45 would hit a 429). "Wrong email address? Change it" → back to 05 with fields kept. Button "Verify your Email" disabled under 6 digits, spinner while verifying. "Didn't receive the email? Check your spam folder" stays helper text, not blue. |
| 07 | **Passkey offer (NEW — missing)** | — | After the first successful email-code sign-in when the account has no passkey. Heading "Sign in faster next time"; body "Use your fingerprint, face or screen lock with a passkey. No code to wait for." Primary **"Add passkey"**; secondary **"Not now"**. System sheet handles the rest. Failure → continue and show a non-blocking note. Needs frames: default, adding (loading), failed. |
| 08 | Done, Rider (3/3) | `iPhone 16 - 17` | "You are all set, Tunde." (add comma). Remove the back arrow — the account already exists; back has nowhere to go. CTA "Find a trip" → passenger home. |
| 09 | One Step Before You Drive (3/3) | `iPhone 16 - 22` (recommended over 23 — left-aligned heading matches 05/06; 23's centred style matches 08) | Keep copy. "Verify my ID" → identity-check consent text (`/v1/legal/identity_check`, recorded) → hosted NIN page opens in the browser. Needs frames for: opening/waiting, submitted/pending, rejected with reviewer note + retry, approved. "Do it later" continues onboarding without it. |
| 10 | **Your car (NEW — missing)** | — | Backend only makes an account a driver on `POST /v1/driver/apply` with vehicle details: make, model, colour, plate number, seats. Add this step (heading "Tell us about your car", 5 fields, Continue) for the "I'm driving" path — without it that path leaves the user as a rider. |
| 11 | **Done, Driver! (NEW — missing)** | — | Mirror of 08: check mark, "Done, Driver!", "You're ready to post your first trip", CTA. Note: licence and vehicle document uploads (licence photo/number; vehicle photos, insurance, ownership) are still required before the driver can publish — outside this round, but must be designed before the driver flow is complete. |
| 12 | Login (returning) | `iPhone 16 - 6` redrawn | Heading "Welcome Back"; subtitle "Sign in to continue". Primary **"Sign in with passkey"** (no typing; sheet lists saved passkeys). Divider "or". Email address field + **"Email me a code"** → 06 (without the 1/3–2/3 signup bars). Link "New here? Create an account". Remove Google, Password, "Forgot Password?". Errors: no passkey on device → message pointing to email code; user cancels sheet → stay silently. |

Progress numbering: rider path is Account (1/3) → Code (2/3) → Done (3/3).
Adding "Your car" makes the driver path 1/4 → 2/4 → 3/4 ID → 4/4 Car → Done
(update the step counters accordingly; the intro carousel keeps its 3 dots).

## Flow map

```
Splash (12)
 ├─ signed in ────────────────────────────► home (out of scope)
 ├─ signed out, seen intro ──────────────► Login (12)
 │                                           ├─ passkey ──► home (by role)
 │                                           └─ email code ─► Check email ─► verify
 │                                                              └─► passkey offer if none ─► home (by role)
 └─ first launch ─► Intro 1 (8) ─► Intro 2 role (9) ─► Intro 3 (10) ─► Get Started
                       ├─ "I need a ride" ─► Create account (18) ─► Check email (19) ─► [Passkey offer]
                       │                                                                └─► Done, Rider! (17) ─► Find a trip
                       └─ "I'm driving" ───► Create account (18) ─► Check email (19) ─► [Passkey offer]
                                                                                            └─► ID check (22) ─► Your car (new)
                                                                                                 └─► Done, Driver! (new) ─► driver home
```

"Already have an account? Login" on the intro slides goes to Login; after
sign-out the app opens on Login, not the intro.

## Backend contract (from `docs/api.md`)

| Step | Call | Notes |
|---|---|---|
| Create account → Continue | `POST /v1/auth/otp/request {email}` | Max 1 code/minute. Keep name/phone locally until verified. |
| Check email → Verify | `POST /v1/auth/otp/verify {email, code}` | Creates the account if new; returns session (`role = rider`). 400 on wrong code. |
| After first verify | `PATCH /v1/me {full_name, phone}` | Phone as `+234...` (local `0803...` is converted). |
| Consent | `GET /v1/legal/privacy_notice` (public) + `POST /v1/me/consents {document:"privacy_notice", version}` (after auth) | Send the exact version that was displayed. A 403 `consent_required:<doc>` means show it and re-record. |
| Passkey offer | `GET /v1/auth/passkeys` → if empty, `POST /v1/auth/passkeys/register/begin`, Credential Manager create, `.../register/finish?name=` | "Not now" skips. Failure never blocks onboarding. |
| Login passkey | `POST /v1/auth/passkeys/login/begin` → Credential Manager get → `.../login/finish?ceremony_id=` | Usernameless; the system sheet shows saved passkeys for the domain. |
| Login email code | `POST /v1/auth/otp/request` → 06 → `POST /v1/auth/otp/verify` | Same screens, no "Done" step: route by `role`. |
| Verify my ID | `GET /v1/legal/identity_check` + consent → `POST /v1/verification/nin/start` → open `url` in browser → on return `GET /v1/verification` | Status: `submitted`, `approved`, `rejected` (+ `note`). |
| Your car | `POST /v1/driver/apply {vehicle_make, vehicle_model, vehicle_color, plate_number, seats}` then `POST /v1/auth/refresh` | Role becomes `driver`. |

All error messages go through the app's standard error mapping (network,
server message, fallback), rendered inline under the form or with the OTP
error style.

## Copy deck (final strings)

- Splash: `THE TRANSPORTER`
- Intro 1: "Share the Journey" / "Find a ride going your way across Nigeria, or fill your empty seats and split the cost" / Continue / Already have an account? Login
- Intro 2: "How do you want to use the app?" / "Pick one for now. You can change this later." / I need a ride — "Find a trip and book a seat" / I'm driving — "Post trips you're already taking" + badge "ID Check" / Continue
- Intro 3: "Travel with people you can Trust" / Verified ID — "Drivers confirm their NIN with a selfie" / Pay after approval — "Send the fare once the driver accepts your seat" / Rated after every trip — "Drivers and riders rate each other" / Get Started
- Create account: "Create Your Account" / "It takes a minute. We'll email you a code to confirm it's you." / Full name, Email address, Phone number (+234) / "We'll send your code here" / "By continuing, you agree to our Privacy Policy." / Continue / Already have an account? Login
- Check email: "Check Your Email" / "Enter the 6-digit code we sent to {email}" / "Didn't receive the email? Check your spam folder" / "Resend code in 1:00" / "Wrong email address? Change it" / Verify your Email / "Incorrect code, please check and try again."
- Passkey offer: "Sign in faster next time" / "Use your fingerprint, face or screen lock with a passkey. No code to wait for." / Add passkey / Not now
- Done, Rider: "Done, Rider!" / "You are all set, Tunde. Find a seat on a trip someone is already taking." / Find a trip
- ID check: "One Step Before You Drive" / "We check every driver's ID before their first trip. Have your NIN ready. You'll also take a quick selfie." / Verify my ID / Do it later
- Your car: "Tell us about your car" / Vehicle make, Model, Colour, Plate number, Passenger seats / Continue
- Done, Driver: "Done, Driver!" / "You're ready to post your first trip." / Continue
- Login: "Welcome Back" / "Sign in to continue" / Sign in with passkey / or / Email address / Email me a code / New here? Create an account

## Figma checklist for this iteration

- [ ] Splash 12: fix clipped bottom wordmark.
- [ ] Delete the three blank grey strip exports (or re-export as real boards).
- [ ] Lock the intro to 8 / 9 / 10; discard 11, 13, 14, 15 and 5.
- [ ] Redraw Login (6) and Create account (5/18) without password/Google/forgot; add Privacy Policy line (no Terms yet).
- [ ] Add the **Passkey offer** frame + loading/failed states.
- [ ] Add **Your car** and **Done, Driver!** frames (or move vehicle details elsewhere — see open question 1) and update step counters.
- [ ] Add ID-check result frames: waiting, pending, rejected + note, approved.
- [ ] Rename exports by step: `01-splash.png`, `02-intro-1.png`, ... (current `iPhone 16 - 5` names aren't usable as a spec).
- [ ] Apply `DESIGN_CORE.md` variables/styles in Figma (color/primary, type/heading, space/screen, radius/pill, gradient/brand...) and share the Figma link.
- [ ] Remove the blue colour from non-tappable helper texts ("We'll send your code here", the email on 19) or make them tappable.

## Open questions for you

1. **Driver onboarding**: add "Your car" (vehicle details) + "Done, Driver!" to
   this round? Without `POST /v1/driver/apply` the "I'm driving" path never
   actually becomes a driver. Recommended: yes, add both frames; licence and
   vehicle document uploads can come right after, in the driver home.
2. **Terms & Conditions**: drop the Terms link for now (backend only has the
   Privacy Notice), or write a Terms document + endpoint first?
3. **Intro 1**: 8 (map illustration) is my recommendation — confirm, or keep
   the car illustration from 11.
4. **Back arrows**: remove them after the account exists (Done Rider, ID
   step, Your car) — okay?
