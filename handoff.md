# Handoff, 21 December 2026

Start here to continue the build. The plan is in [plan.md](docs/plan.md).

## Where things stand

| Part | State | Brief |
|---|---|---|
| Home, driver home, On the road, Trips page | In the app | |
| Map search, no seat limit (plan step 1) | In the app | |
| Splash, intro, sign up, sign in, driver checklist, vehicle type (plan step 1) | In the app | |
| Licence, vehicle papers, bank details, money history (plan step 3) | In the app, reached from Profile and the checklist | |
| Server: no fixed seat cap, vehicle types, refund and rating fields | Written, with tests | `server.md`, items 1 to 3 |
| Booking, payment ("The ticket"), cancelling, refund state, vehicle art (plan step 2) | In the app: package `booking` | |
| Withdrawals approved by hand, late-cancellation penalties | Server, admin page and app. Penalties need `LATE_CANCEL_REFUND` in `backend/.env` | |
| Phone notifications, ratings (plan step 4) | Server and app. Push is off until the two Firebase secrets are in place | |

The briefs are in `.claude-design/briefs/`, one per helper, and are complete
instructions. All of them are done.

### Not tried on a real phone yet

- The numbered pins, the pin under the moving map and both map providers. Tests use an empty map.
- The system splash handing over to ours on Android 12 and later, and the older one below it.
- Taking a photo of a paper on a phone with little memory.
- Saving a real bank account, paying for a booking and sending a withdrawal, which need Kuda.
- Push notifications, which need the two Firebase secrets below.

## Design specs (`.claude-design/lab/`)

Open the HTML files in a browser.

- `round3.html`: Home, driver home, On the road. Approved and built.
- `flow.html`: Trips page, A was chosen and built. The rest was replaced by round two.
- `flow2.html`: Search (rider and driver, approved) and first launch, **B "Straight to Home" is the chosen one**.
- `pay.html`: payment. **A "The ticket" is the chosen one** (phone `pay-a`). Ignore B and C.
- 3D art is in `lab/img/`, made in Blender by `art/kit.py`. Don't use `group.webp` or `wait.webp` in onboarding.
- `*.out.js` files are built: `node .claude-design/art/mkflow2.js` and `mkpay.js`.
- Delete `.claude-design/` once step 2 is built too and its art is in the app.

## Decisions by the owner

- Bank transfer is the only payment method.
- Refunds and payouts are withdrawn by the person with a button, riders and drivers alike. Nothing is sent by itself: an admin checks and approves every withdrawal first (admin > Withdrawals), at least for now.
- Late cancellation by the rider can cost part of the fare (`LATE_CANCEL_REFUND`). The owner chose `24h:75,2h:50`: 75% back under 24 hours before pickup, 50% under 2 hours. The driver shares the kept part like a normal fare. Without the setting, the full fare comes back.
- One profile for everyone. Driving adds to it: riders see Become a driver there, drivers see their papers.
- No fixed seat limit per booking. The registered vehicle sets it.
- Search has no vehicles, date or seats. Its button returns to Home, where date and seats are picked. Same for drivers.
- No "You're all set" screens, no person in yellow in launch art.
- Driver home never reuses the rider's ticket.
- Two approval methods, chosen by the driver for each trip: manual (the driver answers each request) and automatic. Manual is the default.
- Use several helpers in parallel, on Sonnet at medium or high effort.

## Working rules

- Commit and push straight to `main`. No branches or pull requests unless asked.
- Never add attribution lines to commits or pull requests: no `Co-Authored-By`, no "Generated with". The message explains the reasoning.
- Colours, sizes and motion come from `packages/tokens/tokens.json`; run its build.
- Tests come with each flow. CI must pass, and every push to `main` makes a test build.
- There is no hosted server yet: the owner runs the API locally and opens it through a tunnel. Migrations run when it starts.

## Needed from the owner for phone notifications

1. Done: a Firebase project with the Android app `ng.transporter.app`.
2. Done: the contents of `google-services.json` as a GitHub Actions secret named `GOOGLE_SERVICES_JSON`. The file is ignored by git.
3. A service account key (Project settings, Service accounts). It is a real secret: put it in the server's `FIREBASE_SERVICE_ACCOUNT_JSON` variable, never in git or chat.

## Next steps, in order

1. One full trip on two phones (plan step 5): the owner runs the API and the tunnel. Fix what comes out of it.
2. Delete `.claude-design/` once the owner is happy with the look on a phone.
3. Tidy up: the API client and `RealtimeClient` still have the old on-demand ride calls and events. No screen uses them.

There may be no Android SDK where you work: GitHub Actions is the build. `docs/api.md` and
`docs/trip-lifecycle.md` describe the server. `DESIGN.md` has the design rules, with the settled look
in section 6.1. `ScreenPicturesTest` draws the new screens into CI's test reports.
