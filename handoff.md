# Handoff, 21 December 2026

Start here to continue the build. The plan is in [plan.md](docs/plan.md).

## Where things stand

| Part | State | Brief |
|---|---|---|
| Home, driver home, On the road, Trips page | In the app | |
| Server: no fixed seat cap, vehicle types, refund and rating fields | Written, with tests | `server.md`, items 1 to 3 |
| Server: phone notifications | Not started | `server.md`, item 4 |
| App: booking and payment | Only the data fields, the booking event and the road car art. No screens | `booking.md` |
| App: map search | Not started | `search.md` |
| App: splash, onboarding, sign-in, driver checklist | Not started | `launch.md` |
| Payment screen look | Three directions drawn, waiting for the owner's pick | `lab/pay.html` |
| Licence and vehicle papers, bank details, money history | Not started, no brief yet | plan step 3 |

The briefs are in `.claude-design/briefs/`, one per helper, and are complete
instructions. The app still limits riders to 8 seats (`MAX_BOOKING_SEATS`);
removing it is in `search.md`.

## Design specs (`.claude-design/lab/`)

Open the HTML files in a browser.

- `round3.html`: Home, driver home, On the road. Approved and built.
- `flow.html`: Trips page, A was chosen and built. The rest was replaced by round two.
- `flow2.html`: Search (rider and driver, approved) and first launch, **B "Straight to Home" is the chosen one**.
- `pay.html`: payment. A "The ticket" is recommended, not yet approved.
- 3D art is in `lab/img/`, made in Blender by `art/kit.py`. Don't use `group.webp` or `wait.webp` in onboarding.
- `*.out.js` files are built: `node .claude-design/art/mkflow2.js` and `mkpay.js`.
- Delete `.claude-design/` once steps 1 and 2 are built and the art they use is in the app.

## Decisions by the owner

- Bank transfer is the only payment method.
- No fixed seat limit per booking. The registered vehicle sets it.
- Search has no vehicles, date or seats. Its button returns to Home, where date and seats are picked. Same for drivers.
- No "You're all set" screens, no person in yellow in launch art.
- Driver home never reuses the rider's ticket.
- (Not yet confirmed by the owner) The Notion page says every booking needs driver approval, but the server also allows automatic approval. Both were kept, manual by default.
- Use several helpers in parallel, on Sonnet at medium or high effort.

## Working rules

- Commit and push straight to `main`. No branches or pull requests unless asked.
- Never add attribution lines to commits or pull requests: no `Co-Authored-By`, no "Generated with". The message explains the reasoning.
- Colours, sizes and motion come from `packages/tokens/tokens.json`; run its build.
- Tests come with each flow. CI must pass, and every push to `main` makes a test build.
- Ask the owner before touching the live server. It still needs migrations 0017 to 0019.

## Needed from the owner for phone notifications

1. A Firebase project with an Android app registered as `ng.transporter.app`.
2. Its `google-services.json`. It is ignored by git, so add its contents as a GitHub Actions secret.
3. A service account key (Project settings, Service accounts). It is a real secret: put it in the server's `FIREBASE_SERVICE_ACCOUNT_JSON` variable, never in git or chat.

## Next steps, in order

1. Check the latest CI run on `main` (`gh run list`). It had not finished when this was written. The new server database tests only run there.
2. Ask the owner to pick a payment look (A, B or C) and to confirm automatic approval.
3. Do `launch.md`, `search.md`, `booking.md` and `server.md` item 4, in parallel if you can. They touch some of the same files (`MainActivity.kt`, `TransporterApi.kt`, `Models.kt`, `tokens.json`, `Artwork.kt`), so keep edits there small and rebase often.
4. Then plan steps 3 to 5.

There may be no Android SDK where you work: GitHub Actions is the build. `docs/api.md` and
`docs/trip-lifecycle.md` describe the server. `DESIGN.md` has the design rules, and still needs
the settled design language written in, as does `docs/design/ONBOARDING_FLOW.md` (plan step 1).
