# API reference (v1)

Base URL: `https://api.yourdomain.ng`. JSON in, JSON out. Money is always in
**kobo** (`fare_kobo: 85000` = N850).

Auth: `Authorization: Bearer <access_token>`. Access tokens last 15 minutes;
call `/v1/auth/refresh` with the refresh token to get a new pair.

Errors look like `{"error": {"code": "conflict", "message": "..."}}`.

## Auth

| Method | Path | Who | Notes |
|---|---|---|---|
| POST | `/v1/auth/otp/request` | public | `{email}`. Max one code per minute. |
| POST | `/v1/auth/otp/verify` | public | `{email, code}` -> session. Creates the account if new. |
| POST | `/v1/auth/refresh` | public | `{refresh_token}` -> new session (old token revoked). |
| POST | `/v1/auth/logout` | public | `{refresh_token}` |
| POST | `/v1/auth/passkeys/login/begin` | public | -> `{ceremony_id, options}` |
| POST | `/v1/auth/passkeys/login/finish?ceremony_id=` | public | Body: the platform's credential JSON, untouched -> session |
| POST | `/v1/auth/passkeys/register/begin` | user | -> `{options}` |
| POST | `/v1/auth/passkeys/register/finish?name=` | user | Body: the platform's credential JSON, untouched |
| GET | `/v1/auth/passkeys` | user | Your passkeys |
| DELETE | `/v1/auth/passkeys/{id}` | user | |

Passkey login is usernameless: the phone or browser lists the passkeys it has
for our domain, so the user never types an email. `options` goes straight to
Android's Credential Manager (`requestJson`) or the browser's WebAuthn API.

Session: `{access_token, refresh_token, user_id, role}`.

## Profile

| Method | Path | Who | Notes |
|---|---|---|---|
| GET | `/v1/me` | user | |
| PATCH | `/v1/me` | user | `{full_name?, phone?}`, phone as `+234...` |

## Places and fares

| Method | Path | Who | Notes |
|---|---|---|---|
| GET | `/v1/pickup-points?city=Lokoja` | public | Active points |
| GET | `/v1/pickup-points/nearby?lat=&lng=` | public | 5 closest |
| GET | `/v1/quote?from=&to=&seats=` | public | `{fare_kobo, distance_m, duration_s, seats, estimated}` |

`estimated: true` means no road distance is stored for that pair yet, so a
straight-line estimate was used. Load real ones with `PUT /v1/admin/point-distances`.

## Trips

| Method | Path | Who | Notes |
|---|---|---|---|
| POST | `/v1/trips` | rider | `{pickup_point_id, dropoff_point_id, seats, payment_method: "wallet"\|"cash"}` |
| GET | `/v1/trips` | user | Your history (as rider, or as driver) |
| GET | `/v1/trips/{id}` | rider/driver of trip | Includes `driver` and `driver_location` once matched |
| POST | `/v1/trips/{id}/cancel` | rider or driver | `{reason?}` |
| POST | `/v1/trips/{id}/accept` | driver | Only the driver it's offered to |
| POST | `/v1/trips/{id}/decline` | driver | Passes it to the next driver |
| POST | `/v1/trips/{id}/arrived` | driver | |
| POST | `/v1/trips/{id}/start` | driver | |
| POST | `/v1/trips/{id}/complete` | driver | Wallet trips are charged here |

See [trip-lifecycle.md](trip-lifecycle.md) for the state machine.

## Drivers

| Method | Path | Who | Notes |
|---|---|---|---|
| POST | `/v1/driver/apply` | user | Vehicle details. Then refresh your session (role becomes `driver`). |
| GET | `/v1/driver/me` | driver | Profile, approval status, online flag |
| POST | `/v1/driver/online` | approved driver | `{lat, lng}` |
| POST | `/v1/driver/offline` | driver | |
| POST | `/v1/driver/location` | driver | `{lat, lng}`. Fallback; prefer the WebSocket. |

## Wallet

| Method | Path | Who | Notes |
|---|---|---|---|
| GET | `/v1/wallet` | user | `{balance_kobo}` |
| GET | `/v1/wallet/entries` | user | Ledger, newest first |
| POST | `/v1/wallet/virtual-account` | user | Your personal top-up account number (created on first call) |
| POST | `/v1/webhooks/payments` | provider | Bank calls this when a transfer lands |

## Admin

| Method | Path | Notes |
|---|---|---|
| GET | `/v1/admin/drivers?status=pending` | |
| POST | `/v1/admin/drivers/{id}/approve` | |
| POST | `/v1/admin/drivers/{id}/suspend` | Also takes them offline |
| GET | `/v1/admin/pickup-points` | Includes inactive |
| POST | `/v1/admin/pickup-points` | `{name, area, city, lat, lng, active}` |
| PUT | `/v1/admin/pickup-points/{id}` | Same body |
| PUT | `/v1/admin/point-distances` | `{distances: [{from_point_id, to_point_id, distance_m, duration_s}]}` |
| GET | `/v1/admin/trips?status=` | Latest 100 |
| GET | `/v1/admin/overview` | Dashboard numbers: money, people, trips, 14-day series, latest ledger |
| GET | `/v1/admin/users?role=rider\|driver\|admin` | People list with trip count and balance |
| GET | `/v1/admin/ledger` | Latest 200 money movements |

To make yourself admin: `UPDATE users SET role = 'admin' WHERE email = '...';` then refresh your session.

## Realtime (WebSocket)

Connect to `GET /v1/ws` with the access token (header, or `?token=` from a browser).

Server -> app events, all shaped `{type, data}`:

| type | to | data |
|---|---|---|
| `trip.offer` | driver | `{trip, pickup_name, dropoff_name, distance_to_pickup_m, expires_in_s}` |
| `trip.offer_expired` | driver | `{trip_id}` |
| `trip.matched` | rider | trip with `driver` details |
| `trip.driver_arrived` / `trip.started` / `trip.completed` | rider | trip |
| `trip.cancelled` | other party | trip |
| `trip.no_drivers` | rider | trip (already cancelled) |
| `driver.location` | rider on that trip | `{lat, lng}` |

App -> server (drivers only): `{"type": "location", "lat": 7.80, "lng": 6.74}` every ~5 seconds while online.

If the socket drops, reconnect and re-fetch the trip over REST. Events are not replayed.
