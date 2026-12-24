# Admin site: the build plan

The instruction for whoever builds the admin site next, person or subagent. It
is built in three stages. Finish a stage, with CI green, before starting the
next. Tell the owner when each one is done and carry on: no need to wait for him.

## Before you start

- The site already works: `web/admin` (Vite, React, TypeScript, wouter) with
  Overview, Checks, Withdrawals, People and Trips. **Extend it, don't redo it.**
  Read `web/admin/README.md`, `src/components/` and `src/pages/Withdrawals.tsx`
  first: that page is the pattern to copy.
- The API is Go in `backend/`. Admin endpoints live with their feature
  (`money`, `verification`, `drivers`, `trip`) and are listed in `docs/api.md`.
- It runs on Cloudflare at https://admin.transporter.robin-syndicate.xyz. Pushes
  to `main` deploy it, so `main` must always work.

## Rules

- Work straight on `main`: `git fetch`, `git rebase origin/main`, push. Never
  force-push. No co-author or attribution lines. Commit messages say why.
- Reuse `Table`, `Sheet`, `Status`, `Segmented`, `PageHead` and `ErrorNote`.
  Colours, sizes and spacing come from `packages/tokens` only.
- It is used on a phone first. Check every screen at 360px wide.
- Plain, short English. No sample data on real screens. No em dashes.
- Anything that moves money, blocks someone or can't be undone asks first, and
  says exactly what will happen.
- The server decides who may do what. Hiding a button is not a permission.
- Every new endpoint gets a test against a real database (`dbtest`), including
  one for the person who is **not** allowed, and a row in `docs/api.md`.
- New migrations only. The next number is one after the last in
  `backend/migrations`. Never edit one that is already pushed.
- No new dependency unless there is no sensible way without it. Say why.
- Never put a secret in the repo, a log or the browser bundle.
- Everything must fit free plans (Cloudflare, Neon, Resend, Firebase).

## Roles

Two roles: `super_admin` and `admin`. Today's `admin` accounts become
`super_admin` in the migration, so the owner isn't locked out.

| Can they | Admin | Super admin |
|---|---|---|
| See overview, people, trips and bookings | yes | yes |
| Decide ID, licence and vehicle checks | yes | yes |
| Suspend a driver, block a passenger, undo either | yes | yes |
| Cancel a trip or a booking (refunds still wait for approval) | yes | yes |
| See account numbers in full | last 4 digits | yes |
| Approve, send back or retry a withdrawal | no | yes |
| Refund a no-show fee | no | yes |
| Add, remove or change admins | no | yes |
| Change commission and refund rules (stage 3) | no | yes |

Things to get right:

- The role is inside the access token, which lasts 15 minutes. Taking someone's
  role away must also end their sessions, and money actions must check the role
  in the database, not only in the token.
- Search the backend and the apps for every place that compares with `"admin"`
  (guards, sign-in on the site, account deletion) and handle both roles.
- The last super admin can't be removed or demoted, and nobody changes their
  own role.
- Nobody approves their own withdrawal. That rule exists already: keep it.

## Stage 1: must have (done, December 2026)

1. [x] **Roles**, as above, with an Admins page for super admins: list, add by email
   (the person must have signed in once), change role, remove.
2. [x] **Person page** at `/people/:id`: details, photo, role and status, checks,
   trips they drove, bookings they made, money in and out, average rating and
   the ratings behind it, bank account. Reached by tapping a name anywhere:
   People, Trips, Withdrawals, Checks. Deleted accounts say so and show nothing
   personal.
3. [x] **Search** in the frame of every page: name, phone (with 0 or +234), email or
   plate number. At least 3 characters. Results open the person page.
4. [x] **Block a passenger**, with a reason. A blocked person can't book, publish or
   become a driver, and the app tells them to contact support. They can still
   withdraw money that is theirs. Bookings they already have stay until an admin
   cancels them: show those before confirming.
5. [x] **Reason when suspending a driver**, required, kept, and shown on their page.
   Show the upcoming trips it affects before confirming.
6. [x] **Alerts** when an ID check or a withdrawal starts waiting:
   - Web push for admins who turn it on, per browser. Use Firebase, which the
     server already sends through (`internal/push`): allow `web` as a device
     platform, add a service worker to the site, and a switch in Account.
   - Email for admins who haven't, at most one every 15 minutes, saying how many
     are waiting. Resend's free plan has a small daily limit.
   - Withdrawals alert super admins only.
   - Neither names the person, the amount or the bank: lock screens are public.
   - On iPhone, web push needs the site added to the Home Screen, so ship a web
     app manifest and say so next to the switch.
   - The Firebase web config and public push key are not secrets, but ask the
     owner for them. Without them, email still works and the switch is hidden.

**Done when:** an admin and a super admin each see only what the table allows
(proved by server tests) and CI is green.

What was decided on the way:

- Every admin request reads the role from the database, not only the money ones.
- The admin title is kept apart from the app role: `users.admin_role` is
  `admin` or `super_admin`, and `users.role` stays `rider` or `driver`. So a
  driver can be made an admin and keeps the driver side of the app.
- An admin can't be blocked until a super admin removes them as an admin.
- Suspending or blocking a driver leaves their published trips up until an admin
  cancels them. (Since stage 2 nobody new can book them.)
- Blocks and suspensions live in `restrictions` with their reasons, also after
  they are lifted. The activity log in stage 2 can build on that.
- Alert emails stop at 50 a day, because sign-in codes share the same allowance.

## Stage 2: should have (done, December 2026)

1. [x] **Cancel and refund one booking**, with a reason, the refund shown before
   confirming. A cancellation by us always gives back the full fare.
2. [x] **Activity log**: who approved, rejected, suspended, blocked, cancelled,
   refunded or changed a role, on whom, when and why. Written in the same
   database transaction as the action. Nobody can edit or delete it. Super
   admins see all of it; the person page shows what concerns that person.
3. [x] **Low ratings**: drivers under 4.0 with at least 5 ratings, lowest first.
4. [x] **Older records**: load more on Trips, money and People, searched on the
   server.
5. [x] **Download money** as CSV for a date range. Super admin only, and in the log.
   Guard against cells that start with `=`, `+`, `-` or `@`.

What was decided on the way:

- A suspended or blocked driver's trips stay up but take no new bookings. Seats
  people already hold carry on until an admin cancels them.
- A booking can also be cancelled while the trip is on the road. The driver isn't
  paid for that passenger.
- If the refund changed since it was shown, nothing is cancelled and the admin
  looks again.
- The log starts with stage 2: earlier actions aren't in it. It holds no account
  numbers or NINs. Closing an account leaves the entries, but the site no longer
  shows the reasons, which could say something personal.
- A money download is logged before the file starts, so one that fails halfway is
  logged too.
- Low ratings count only what passengers gave someone for driving.
- Lists keep the server's order: sorting only the loaded part would mislead.
  The counts next to the filters on Trips and People are gone for that reason.

## Stage 3: later (done, December 2026)

1. [x] **Commission and refund rules** changed from the site instead of `.env`. A
   change applies to new bookings only: keep the rule each booking was made
   under. Show an example fare before saving.
2. [x] **Routes**: the busiest ones, and searches that found no ride. Store places
   and dates only, never who searched.

What was decided on the way:

- The three `.env` values only make the first rule, when none is saved. Saved
  rules can't be changed or deleted, and every booking points at the one it was
  made under. A booking with none falls back to the `.env` values.
- Payout, late-cancel refunds, no-show refunds and the overview commission all
  use each booking's own rule.
- Searches are kept for 90 days as place names, coordinates rounded to about
  1 km, the travel day, the day of the search and how many rides came back.
- Busiest routes group trips by first and last stop name, so two stops in one
  town are separate routes.
- On a phone, every page, Rules and Routes included, is in the sidebar that
  slides in from the menu button.

## At the end of each stage

Update this file (tick what is done), `docs/api.md` and `web/admin/README.md`.
Then report in a few lines: what works, what was tested, what wasn't, and what
the owner has to do.
