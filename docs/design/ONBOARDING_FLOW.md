# First launch and sign-in

Splash, intro, sign up, code, passkey, the driver's ID and car, and how it all ends on Home.
Built in `ng.transporter.onboarding`. The road is `ui/Road.kt`; values come from
`packages/tokens/tokens.json`.

## Decisions

1. **One road.** Every screen shows the same road and car on top and a white sheet below
   (`RoadScreen`). The intro slides along it. Later steps fade into each other, so it stays still.
2. **The splash never waits.** The system splash is brand blue with the logo; ours continues from
   the same place and lasts only as long as reading the session. Signed in goes to Home. Signed
   out opens the logo like a round window onto the road.
3. **Ride or drive is the last page of the intro**, and the only question. Skip goes there.
4. **No Done screens.** The car drives off (`WelcomeScreen`), Home rises, and says
   "Welcome, Tunde" and "Where to first?" once. Returning people get the normal greeting.
5. **Email code and passkeys only.** No passwords, no Google sign-in.
6. **No promise of live trip sharing**: it isn't built.
7. **Nobody in yellow** in the art: never use `group.webp` or `wait.webp` here.

### Passkey vs "fingerprint login" (for copy)

A **passkey** is a credential created by the server (WebAuthn) and kept by the
phone's credential provider (Google Password Manager, or a password manager /
security key). The phone asks for fingerprint / face / screen lock only to
unlock it. The server verifies a signature, and it can sync to the user's
other devices through their provider. "Enable fingerprint to log in" is a
different, device-local feature (wrap a stored token in Android Keystore
behind `BiometricPrompt`); it doesn't work on a new phone. UI copy therefore
says **"Sign in with a passkey"** and explains it with "uses your fingerprint,
face or screen lock".

Passkeys need the real https domain + `deploy/assetlinks.json`; on local dev
the system sheet may be unavailable, so the email-code path is always shown.

## Screens and copy

| Screen | Copy and behaviour |
|---|---|
| Splash | Logo, "THE TRANSPORTER" |
| Page 1 | "Share the journey" / "Find a ride going your way across Nigeria, or fill your empty seats and split the cost." / Skip / Continue |
| Page 2 | "Travel with people you can trust" / Checked drivers, Rated after every trip, Not picked up? You get your money back / Skip / Continue |
| Page 3 | "How will you travel?" / "You can switch any time." / "I need a ride", "I'm driving" / Get started, off until one is picked |
| All pages | Dots, Back from page 2, "I already have an account" |
| Sign up | "Create your account" / Full name, Email address, Phone number / Privacy Policy / "Email me a code". Problems show under each field after the first try |
| Code | "Check your email" / six boxes, the sixth digit sends it / "Send again in 1:00", then "Send again" / "Change email". Wrong code: "That code didn't work. Check it and try again." and the boxes empty. No connection: the code stays, with "Try again" |
| Code, half done | "Nearly there" / "Your email is confirmed. We still need to save your details." / "Try again" |
| Passkey | "Sign in faster next time" / "Create a passkey" / "Not now". Only when the account has none |
| ID check (drivers) | "Let's check your ID" / "Verify my ID", consent, then the browser / "Finish in your browser", "Check status" / "ID verified" / "We couldn't verify your ID" with the reviewer's note / "Do it later" always |
| Car (drivers) | "What do you drive?" / Car (4), SUV or minivan (7), Minibus (18), Bus (60) / make, model, colour, plate / seats, up to the type's limit |
| Welcome back | "Sign in with a passkey" / "or get a code by email" / "Email me a code" / "New here? Create an account" |

## Before your first trip

The driver's Home lists Email, Your ID, Your car, Driver's licence and Vehicle papers until all are
done. Status comes from `GET /v1/verification` and `GET /v1/driver/me`: Add, Being checked, Fix
(with the reviewer's note) or Approved. It is read again each time the driver comes back to Home.
Until then a driver with no trips doesn't see an empty list of requests.

## Flow

```
Splash
 ├─ signed in ───────────────► Home
 ├─ seen the intro ──────────► Welcome back ─► passkey ─► Home
 │                                        └─► code ─► [passkey offer] ─► Home
 └─ first launch ─► pages 1 to 3 ─► sign up ─► code ─► [passkey offer]
                                     riders ─► the car drives off ─► Home
                                     drivers ─► ID check ─► car ─► the car drives off ─► Home
```

A rider who starts driving from Home sees the ID check and the car, then returns to Home.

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
| Your car | `POST /v1/driver/apply {vehicle_make, vehicle_model, vehicle_color, plate_number, seats, vehicle_type}` (sent again without `vehicle_type` if an older server refuses the field) → `POST /v1/auth/refresh` |

Errors use the app's standard mapping (`Throwable.userMessage()`), shown
where they happened.

The PNG exports in this folder show the first version and are kept only for reference.
