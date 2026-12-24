# Admin dashboard

Vite + React + TypeScript single-page app. Builds to static files that Cloudflare
serves, so it costs nothing on our server.

It looks like a quiet work tool: one sidebar with every page and a count of what
is waiting, dense lists, and detail pages laid out as properties. On phones the
sidebar slides in from the menu button. Light and dark follow the device, or
the switch at the bottom of the sidebar (kept in this browser only). Search
anyone or jump to a page with Ctrl K (Cmd K on a Mac) or "/", and press "g" then
O, C, W, P, T or R to go to Overview, Checks, Withdrawals, People, Trips or
Routes. Colours are mixed from the shared tokens in `styles.css`. The app's 3D
art (`public/art`, copied from the Android app) appears on the overview cover,
sign-in and the missing-page screen only.

```
src/
  main.tsx            routes + Sentry
  api.ts              types, fetch wrapper, session + token refresh
  auth.ts             passkey and email-code sign-in (admins and super admins)
  push.ts             alerts in this browser (Firebase, loaded only when used)
  hooks.ts            useApi, useList, useSession, useIsSuper, useMediaQuery
  theme.ts            light, dark or same as the device
  fare.ts            the rules' types and the fare sums for the example on Rules
  format.ts           naira and date formatting
  components/
    Table.tsx         THE table: the only file that imports @tanstack/react-table
    DayStrip.tsx      14-day fares chart
    Shell.tsx         app frame: sidebar, phone bar, keyboard shortcuts
    Command.tsx       search people and pages (Ctrl K)
    Icon.tsx          the small line icons
    restrict.tsx      suspend a driver, block a person
    ui.tsx            Status, Segmented, Sheet, PageHead, PersonLink, ReasonForm, ErrorNote
  pages/              Overview, Checks, Withdrawals, People, Person, Trips, Routes, Activity,
                      Admins, Rules, Account, SignIn
public/sw.js          shows alerts, also while the site is closed
```

## Tables

Pages never touch TanStack. They describe columns and pass rows:

```tsx
<Table
  label="Passengers"
  rows={data?.users}
  loading={loading}
  rowKey={(p) => p.id}
  columns={[
    { key: "name", header: "Passenger", value: (p) => p.full_name, phone: "title", sortable: true },
    { key: "trips", header: "Trips", value: (p) => p.trips, align: "end", phone: "aside", sortable: true },
  ]}
  searchPlaceholder="Search passengers"
  actions={(p) => <button>...</button>}
  empty="No passengers yet."
/>
```

You get sorting, search, paging, skeleton rows and an empty state. On phones
each row turns into a stacked item: `phone: "title" | "detail" | "aside" | "hide"`
decides where each column goes. Tables in a `Sheet` take `stacked`: that layout
on every screen.

Lists that keep growing (trips, people, money, the activity log) load 50 rows at
a time. Pass `list` instead of `rows` and `loading`; the server searches and
orders them, and "Load more" gets older rows:

```tsx
const trips = useList<AdminTrip>("/v1/admin/trips", "trips", (t) => t.id, "status=published");
<Table list={trips} ... />
```

## Roles

`admin` and `super_admin`: the table is in `docs/admin-plan.md`. The server
decides, from the role in the database on every request. `useIsSuper()` only
hides what a plain admin can't use. Super admins add others on the Admins page.

Use `PersonLink` wherever a name is shown, so it opens that person's page.

## Activity log

Every admin action is written down by the server in the same transaction, and
the database refuses to change or delete an entry. Super admins read all of it
on the Activity page; a person's page shows
what concerns them. A new kind of action needs a name in
`backend/internal/activity` and words in `pages/Activity.tsx`.

## Rules

Commission, the no-show refund and the late-cancel refunds are saved as versions
in the database, not in `.env` (which only seeds the first one). Everyone on the
site reads them on the Rules page; super admins
change them. Saving shows an example N10,000 seat, worked out with the same
whole-kobo sums as the server (`src/fare.ts`), and says plainly that bookings
already made keep their old rules. The server checks the numbers again.

## Routes

The busiest routes and the searches that found no ride, for 7, 30 or 90 days.
Read-only, for both roles. Every successful passenger search is stored in
`route_searches` as: the place names searched (may be empty), the coordinates
rounded to 2 decimals (about 1 km), the day they want to travel, the day they
searched (a date, not a time, so a row can't be matched to a request log) and
how many trips it found. **Never** who searched, seats, address or device.
Rows are deleted after 90 days by the trip worker. Busiest routes come from the
trips themselves (first and last stop name, case ignored), so they don't depend
on searches. A failed search isn't kept and a problem while keeping one never
fails the search.

## Older servers

The site deploys by itself and the server is restarted by hand. Something the
server doesn't know yet says so instead of breaking the page; keep it that way.

## Alerts

When a check or a withdrawal starts waiting, admins get an email, or a
notification in every browser where they turned on the switch in Account. The
settings are the `VITE_FIREBASE_*` values: public ones, kept in
`.env.production`. Leave them empty and the switch is hidden, with emails still
going out. The server needs `FIREBASE_SERVICE_ACCOUNT_JSON` from the **same**
Firebase project; without it everyone gets emails. The private half of the web
push key isn't used anywhere. On an iPhone the site has to be added to the Home
Screen first.

## Run

```bash
cp .env.example .env      # VITE_API_URL points at the Go API
npm install
npm run dev               # http://localhost:5173
```

`npm run dev` and `npm run build` first rebuild the shared design tokens
(`packages/tokens`), so a fresh clone works without any extra step.

The API must allow this origin: `CORS_ORIGINS=http://localhost:5173` and, for
passkeys, `PASSKEY_ORIGINS=http://localhost:5173` with `PASSKEY_RP_ID=localhost`.

To make yourself admin: sign in once with an email code (you'll be told the
account isn't an admin), then run
`UPDATE users SET admin_role = 'super_admin' WHERE email = 'you@example.com';` and sign in again.
The app `role` (rider or driver) stays as it was.

## Deploy

Lives at https://admin.transporter.robin-syndicate.xyz as the Cloudflare Worker
`transporter-admin`.

```bash
npm run deploy    # tokens -> type-check -> build -> wrangler deploy
```

Pushes to `main` that touch `web/admin/` or `packages/tokens/` deploy by
themselves once the repo is connected in Cloudflare (Worker > Settings > Builds):
root directory `web/admin`, build command `npm run build`, deploy command
`npx wrangler deploy`, watch paths `web/admin/*` and `packages/tokens/*`.

The API must allow it, in `backend/.env`: add the address to `CORS_ORIGINS` and
`PASSKEY_ORIGINS`.
