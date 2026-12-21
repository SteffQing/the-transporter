# Admin dashboard

Vite + React + TypeScript single-page app. Builds to static files that Cloudflare
serves, so it costs nothing on our server. Built phone-first: bottom tabs on
phones, a left rail on wider screens.

```
src/
  main.tsx            routes + Sentry
  api.ts              types, fetch wrapper, session + token refresh
  auth.ts             passkey and email-code sign-in (admins only)
  hooks.ts            useApi, useSession, useMediaQuery
  format.ts           naira and date formatting
  components/
    Table.tsx         THE table: the only file that imports @tanstack/react-table
    DayStrip.tsx      14-day fares chart
    Shell.tsx         app frame and navigation
    ui.tsx            Status, Segmented, Sheet, PageHead, ErrorNote
  pages/              Overview, People, Trips, Checks, SignIn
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
decides where each column goes.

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
`UPDATE users SET role = 'super_admin' WHERE email = 'you@example.com';` and sign in again.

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
