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

Session: `{access_token, refresh_token, user_id, role, admin_role}`. `role` is the app role, `rider` or `driver`, and is the role in the access token. `admin_role` is `admin`, `super_admin` or null: the title for the admin site. The two are independent, so an admin can also be a driver.

## Profile

| Method | Path | Who | Notes |
|---|---|---|---|
| GET | `/v1/me` | user | `{id, email, phone, full_name, role, admin_role, driver_status, photo, created_at}`. `role` is `rider` or `driver` (what the person does in the app; applying as a driver makes it `driver`, whatever their admin title). `admin_role` is `admin`, `super_admin` or null. `driver_status` is `pending`, `approved` or `suspended`, or null when there is no driver profile |
| PATCH | `/v1/me` | user | `{full_name?, phone?}`, phone as `+234...` |
| POST | `/v1/me/email` | user | `{email}`: change the email you sign in with. A 6-digit code goes to the NEW address (same lifetime and attempt limit as the sign-in code; one request a minute) -> 202 `{"status":"code sent"}`. 400 for an invalid address or your current one, 409 `that email is already used by another account`, 429 if you ask again within a minute. Nothing changes until you confirm |
| POST | `/v1/me/email/confirm` | user | `{email, code}` with the address the code was sent to -> 200 `{"email": "<new>"}`. The sign-in email changes at once and the OLD address gets a short notice. 400 for a wrong code (`that code is not right`), and 400 `...Ask for a new code` when it expired, was tried too many times or no change is waiting. 409 if someone else took the address meanwhile |

## Legal and consent

| Method | Path | Who | Notes |
|---|---|---|---|
| GET | `/v1/legal/privacy_notice` | public | `{document, version, title, text}` (Markdown) |
| GET | `/v1/legal/identity_check` | public | Short consent text shown before identity uploads |
| GET | `/v1/me/consents` | user | Latest record per document, with `current` |
| POST | `/v1/me/consents` | user | `{document, version}`. Send the version you displayed. |
| POST | `/v1/me/consents/{document}/withdraw` | user | |

A 403 with code `consent_required:<document>` means show that document and ask again.

## Verification

| Method | Path | Who | Notes |
|---|---|---|---|
| POST | `/v1/verification/nin/start` | user | `IDENTITY_PROVIDER=ninja`: returns `{url, expires_at}`. Open it in a browser tab; the result arrives by webhook, so refresh `/v1/verification` when it closes |
| GET | `/v1/verification` | user | Latest check per kind: `submitted`, `approved`, `rejected` (+ `note`), or `withdrawn` (vehicle only: the driver deleted that vehicle, so the new one needs its own papers) |
| POST | `/v1/verification/nin` | user | Manual mode only (409 `use_hosted_check` in ninja mode). multipart: `nin` (11 digits), `nin_slip`, `selfie`. 409 if the NIN is on another account; stored encrypted |
| POST | `/v1/verification/licence` | driver | multipart: `licence_photo`; fields `licence_number`, `date_of_birth` (both required) |
| POST | `/v1/verification/vehicle` | driver | multipart: `photo_front`, `photo_back`, `photo_side`, `photo_interior`, `insurance_certificate`, `ownership_proof`; fields `plate_number`, optional `insurance_policy` |

Images: JPG, PNG, WebP or PDF, 5MB each. A 403 with code
`verification_required:<kinds>` means send the person to those checks.

Passengers don't need any check to book; the NIN check is optional for them
and shows as `passenger_verified` on the requests a driver reviews. Drivers
need `nin`, `licence` and `vehicle` approved before they can publish.

## Maps: Google first, open as fallback

When `PLACES_PROVIDER=google` and `ROUTING_PROVIDER=google`, place search and routing ask Google first and switch to the open providers (`PLACES_FALLBACK`, default `pelias`; `ROUTING_FALLBACK`, default `ors`) on their own while Google is down, then switch back when it works again. Google counts as down on: no API key, HTTP 429 or `OVER_QUERY_LIMIT` / `RESOURCE_EXHAUSTED` (paused 60 s, or the `Retry-After` Google sends), HTTP 403 or `REQUEST_DENIED` or a billing error (paused 15 minutes), and three 5xx or timeouts in a row (paused 60 s). An empty result is not a failure. After a pause one real request tries Google again; if it fails the pause doubles (up to 1 hour). A request that hits a failing Google is answered from the open provider in the same call.

Google's terms say Google places and routes may only be shown on a Google map, so the app asks which map to show and says so when it shows the open one:

| Method | Path | Who | Notes |
|---|---|---|---|
| GET | `/v1/map-config` | anyone | `{"map": "google"}` when Google places and routes are both set up and neither is paused, else `{"map": "open"}`. Never cached (`Cache-Control: no-store`) |

Send the header `X-Map: open` on any `/v1/places/*` or `/v1/routes*` request while the open map is on screen: that request is then answered by the open providers only and never calls Google. No header, or `X-Map: google`, means the normal Google-first behaviour.

## Places

| Method | Path | Who | Notes |
|---|---|---|---|
| GET | `/v1/places/search?q=&lat=&lng=` | user | Towns, cities, areas, highways, junctions, bus stations, markets and landmarks in Nigeria: `{results: [{name, area?, state?, kind?, lat, lng}]}` (`kind`: City, Town, Village, Area, Highway, Expressway, Road, Junction, Bus station, Bus stop, Market, ...). Results are restricted to Nigeria's bounding box. `lat`/`lng` (the rider's location, optional) add a nearby lookup and rank places in their state first; a second lookup covers the whole country. Fewer than 2 characters returns an empty list |
| GET | `/v1/places/reverse?lat=&lng=` | user | The town or city at the rider's coordinates: `{place: {name, area?, state?, lat, lng}}` (used by "Current location") |

Place data comes from HeiGIT Pelias (`https://api.heigit.org/pelias/v1`, using `ORS_API_KEY`; its own 3,000/day quota) plus an Overpass/OpenStreetMap pass for small OSM towns and junctions Pelias misses. Setting `GEOCODER_BASE_URL` to a self-hosted Photon uses that instead (the public `photon.komoot.io` demo is throttled/blocked and ignored). A search is capped at ~4.5s; one failing lookup is skipped, and if no source answers the API returns `503` with code `geocoder_unavailable`.

## Routing

| Method | Path | Who | Notes |
|---|---|---|---|
| GET | `/v1/routes?from_lat=&from_lng=&to_lat=&to_lng=` | user | One driving route between two points, with both ends snapped to the nearest highway. |
| GET | `/v1/routes/alternatives?from_lat=&from_lng=&to_lat=&to_lng=` | user | Up to two driving alternatives (three for an ORS trip over 85 km, see below), each with distance, duration, geometry, snapped endpoints and `via`: the main roads, such as "A2 and F126" (Google gives its route description; for ORS, the roads that carry at least an eighth of the trip, leaving out roads every alternative shares so the names tell them apart; empty when none are named) and `traffic_delay_s`: how much longer today's traffic makes the drive than empty roads (Google only, from its `staticDuration`; left out when a fallback router planned the route, so the app never claims clear roads without data). Drivers send the returned `id` as `route_id` when publishing; the backend matches that geometry against freshly calculated alternatives and stores the exact selected route. `route_index` remains a backwards-compatible fallback. |

Both endpoints return `{id, provider, distance_m, duration_s, geometry: [{lat, lng}, ...], from: {lat, lng, highway?, ref?, distance_m}, to: {...}}`. The snapper prefers nearby `motorway`, `trunk` or `primary` roads and keeps the raw coordinate when no suitable highway is near. The routing provider is OpenRouteService by default, Google Routes when `ROUTING_PROVIDER=google`, or self-hosted OSRM when `ROUTING_PROVIDER=osrm` (with `ROUTING_BASE_URL`). Providers without alternatives return one route. ORS only plans alternatives for short trips, so for a trip over 85 km in a straight line the backend makes them: the direct route, plus up to two routes forced through a point beside the middle of the trip, kept only when they are not much slower (at most 1.6 times the direct drive) and mostly on different roads. Every `geometry` is simplified with Douglas-Peucker (points within 8 m of the line are dropped) and capped at 2000 points. 503 `routing_unavailable` when routing is not configured. `provider` says who planned the route: `google`, `ors` or `osrm`, and `id` starts with it (`ors:3f9a...`, `google:3f9a...`), because Google and ORS plan different corridors between the same towns. Send the whole `id` back as `route_id` when publishing. Honour `X-Map` as described under Maps.

## Trips (passengers)

| Method | Path | Notes |
|---|---|---|
| GET | `/v1/trips/nearby?lat=&lng=&radius_km=&days=&limit=` | Upcoming published journeys whose stored driving route passes within `radius_km` of the passenger location (default 25 km, 1–100); looks ahead `days` (default 7, max 30), returns up to `limit` (default 20, max 50). Results include origin/destination, departure and estimated arrival, distance from the passenger to the route, available seats across the whole route, per-seat contribution and driver card. No pickup point is calculated or exposed by this discovery feed; pickup optimisation happens after the passenger selects a driver. Trips belonging to the caller and fully booked trips are excluded. Actual boarding/alighting points are still calculated by `/search` for a chosen destination. |
| GET | `/v1/trips/search?from_city=&to_city=&date=YYYY-MM-DD&seats=&search_radius_km=&from_lat=&from_lng=&to_lat=&to_lng=` | Trips whose driving route passes the picked places in order (passengers board and get off anywhere along it, not only at stops). With coordinates (`from_lat`/`from_lng`, `to_lat`/`to_lng`; city names may then be blank), each picked place is projected onto the trip's route: the pickup must be within `search_radius_km` (default 10, 5–30; the app offers 10 to 30 in 5 km steps) of the route and the drop-off within 25 km, with the drop-off further along and the pickup still ahead. Without coordinates, city names match the trip's origin/destination cities. Results: `approval` (`manual` or `auto`), `board` and `alight` points on the route (named after the picked places, `distance_from_start_m` = metres along the route, `at` interpolated from the drive time), driver card, `seats_left`, `price_kobo` per seat for that stretch. Each successful search is kept as places and days only, for the admin Routes page (`route_searches`, 90 days) |
| GET | `/v1/trips/{id}?board_m=80000&alight_m=320000` | Route stops, driver card, and for the chosen stretch (metres along the route): seats left and price. `location` while in progress, for people on the trip |
| POST | `/v1/trips/{id}/bookings` | `{board_m, alight_m, board_name?, alight_name?, seats}` (the positions and names from a search result; `seats` is 1 up to the trip's own seats, default 1) -> pending booking. On an `auto`-approval trip the booking is `approved` straight away with `pay_by` set (the seat is held; the boarding code is returned) and `booking.approved` is sent to the passenger. 409 `driver_unavailable` while the driver is suspended or blocked |
| GET | `/v1/bookings` | My bookings with stops, driver card, boarding code while the seat is mine |
| GET | `/v1/bookings/{id}` | |
| POST | `/v1/bookings/{id}/pay` | `{booking, pay_to}`: the booking's own account number, bank, amount, `received_kobo` so far and expiry. Same account on repeat calls. Tell the passenger to send exactly this amount in one transfer; the seat confirms when it arrives (`booking.confirmed` event). A short transfer that gets through is refunded when the window ends, any excess straight away |
| POST | `/v1/bookings/{id}/cancel` | `{reason?, refund_kobo?}`. A paid booking is refunded: `cancel_refund_kobo` on the booking says how much, in full unless the late-cancel rules of that booking apply (`late_cancel` lists them; they are the rules the booking was made under). Send the amount you showed as `refund_kobo`: if it would now be less, you get a 409 `refund_changed` and nothing is cancelled |
| POST | `/v1/bookings/{id}/rating` | `{stars, comment?}` after completion (drivers use it too) |
| POST | `/v1/bookings/{id}/share` | "Share my trip": `{token, url}` for a paid booking whose trip hasn't ended (409 otherwise). Sharing again gives the same link. Passenger only (404 for anyone else). The booking's own page then carries `share_url` |
| POST | `/v1/bookings/{id}/share/stop` | Ends the link. Harmless twice |
| GET | `/v1/share/{token}` | **Public, no token.** What the shared page shows: `{status: not_left\|to_pickup\|on_board, driver_name (first name), vehicle, plate, pickup, dropoff ({name, lat, lng, at}), location ({lat, lng, at} or null), now}`. Nothing about the passenger. 410 `share_ended` once stopped, cancelled, or the trip is over; 404 for an unknown token. `Access-Control-Allow-Origin: *`, `Cache-Control: no-store` |

## Trips (drivers)

| Method | Path | Notes |
|---|---|---|
| POST | `/v1/trips` | `{from: {name, area?, city?, lat, lng}, to: {name, area?, city?, lat, lng}, departure_at, seats, contribution_kobo, notes?, approval?, route_id?}` (`route_id` is the stable ID returned by `/v1/routes/alternatives`; the backend verifies it against freshly calculated alternatives and stores the selected geometry). A `route_id` that starts with a provider (`ors:`, `google:`) is replanned with that same provider, whatever Google's state is now; if that provider can't plan it, the answer is 409 `route_provider_changed` ("The map service changed. Pick your route again.") and the driver picks again. The backend never swaps in the other provider's corridor. An older `route_id` with no provider keeps the Google-first behaviour — drivers don't list stops: the driving route between origin and destination is planned with the routing provider and stored (503 `routing_unavailable` if it can't be). Departure at least 30 minutes ahead and at most 30 days ahead, between 6:00 and 18:00 Lagos time on the minute (400 "trips leave between 6 AM and 6 PM"), and arriving by 20:00 (400 "night trips aren't supported; for this drive leave by …", or "...this drive is too long to finish by 8 PM" when no departure works); `approval` is `manual` (default; the driver approves each request) or `auto` (requests are approved straight away). The origin and destination are the trip's two stops; arrival is the drive time the router reports |
| GET | `/v1/driver/trips` | My trips with pending requests and seats confirmed |
| GET | `/v1/driver/fees` | `{ "commission_pct": 15 }`: the share kept of each seat, as a new booking would be charged now (newest saved rules, else the .env) |
| GET | `/v1/trips/{id}/bookings` | Requests and bookings on my trip |
| POST | `/v1/bookings/{id}/approve` | Holds the seat, starts the payment window. 403 `driver_suspended` or `blocked` while you are |
| POST | `/v1/bookings/{id}/decline` | |
| POST | `/v1/trips/{id}/start` | From 2 hours before departure. Not started within 1 hour after departure: cancelled automatically, everyone refunded |
| POST | `/v1/bookings/{id}/board` | `{code}`: the passenger's 4-digit boarding code, entered at pickup while the trip is in progress. 400 if it doesn't match; 429 after 5 wrong codes |
| POST | `/v1/bookings/{id}/no-show` | The passenger isn't at the pickup point. Allowed from 10 minutes after the planned pickup time, with the driver's live location within 300 m of that point (409 otherwise, with the reason). Boarding them later undoes it |
| POST | `/v1/trips/{id}/complete` | Pays the driver for boarded passengers. A reported no-show gets `NO_SHOW_REFUND_PCT` (default 50%) back and the rest is shared like a fare. Confirmed passengers neither boarded nor reported are refunded in full, so warn the driver before sending it |
| POST | `/v1/trips/{id}/cancel` | `{reason?}`. Refunds everyone. Only before the trip starts |

Bookings carry `boarded_at` (null until the driver enters the code), `no_show_at`
(the driver reported them missing) and, once settled as `no_show`,
`no_show_fee_kobo` (what was kept). Drivers never receive `boarding_code`; only
the passenger sees it.

`GET /v1/bookings` and `/v1/bookings/{id}` also carry `refund_kobo` and
`refund_status` (`ready`, `queued`, `sent` or `failed`; both null when
nothing is being refunded, and always null for the driver) and `my_rating`, the
stars the caller gave (null until they rate). `ready` means the refund
waits until the passenger withdraws it. `GET /v1/trips/{id}/bookings` has
`my_rating` too: the stars the driver gave that passenger.

See [trip-lifecycle.md](trip-lifecycle.md) for the rules.

## Drivers

| Method | Path | Who | Notes |
|---|---|---|---|
| POST | `/v1/driver/apply` | user | `{vehicle_make, vehicle_model, vehicle_color, plate_number, seats, vehicle_type?}`. `vehicle_type` is `car` (up to 4 passenger seats), `suv` (7, minivans too), `minibus` (18) or `bus` (60); left out, it is the smallest type that fits `seats`. 400 when the seats don't fit the type. Then refresh your session (role becomes `driver`; an admin keeps their `admin_role`). |
| GET | `/v1/driver/me` | driver | Profile, status, `vehicle_type`, which checks are verified. Every driver card in search, trips and bookings has `vehicle_type` too |
| DELETE | `/v1/driver/vehicle` | driver | 204. Empties the driver's one vehicle and withdraws its papers (vehicle checks become `withdrawn`, their photos are deleted, the vehicle is no longer verified); 404 when there is none. A vehicle is never edited: delete it and apply again with the new one. With no vehicle, publishing is refused with 403 `vehicle_required` |

A driver is approved automatically once their identity, licence and vehicle checks are approved.

## Wallet

| Method | Path | Who | Notes |
|---|---|---|---|
| GET | `/v1/banks` | user | Banks to choose from |
| GET | `/v1/me/bank-account` | user | `{bank_account}` (masked: bank, last4, account name) or null |
| PUT | `/v1/me/bank-account` | user | `{bank_code, account_number}`. Runs name enquiry; 422 `name_mismatch` if it isn't in your name |
| POST | `/v1/me/devices` | user | `{token, platform}`: `android` for a phone that gets push notifications for you, `web` for an admin's browser that gets alerts. Call after signing in and when Firebase changes the token. 204 |
| DELETE | `/v1/me/devices/{token}` | user | Call when signing out. 204 |
| GET | `/v1/me/notifications` | user | The last 50: `{notifications: [{id, type, title, body, booking_id, trip_id, read, created_at}], unread}`. Saved even when push is off; kept 90 days. The socket sends `notification.new` when there is one |
| POST | `/v1/me/notifications/read` | user | Marks them all read. 204 |
| POST | `/v1/me/notifications/test` | user | Pushes a test to your own phones after 5 seconds. 409 says what is missing |
| DELETE | `/v1/me` | user | Closes the account and deletes personal data; past trips and payments stay without a name. 409 while there is a trip, a booking or money still to settle, or for a suspended driver. 204 |
| PUT | `/v1/me/photo` | user | Multipart `photo` (JPG or PNG, 5MB). Cut to a 512px square -> your profile, with `photo` |
| DELETE | `/v1/me/photo` | user | Back to initials |
| GET | `/v1/photos/{photo}` | user | The JPEG. Drivers' `photo` is on their card |
| GET | `/v1/me/impact` | user | `{shared_rides, shared_km, co2_saved_grams}`: an estimate, one average petrol car (165 g/km) per completed booking you rode or drove |
| GET | `/v1/support` | anyone | `{email, whatsapp}` from `SUPPORT_EMAIL` and `SUPPORT_WHATSAPP`; blank when unset |
| GET | `/v1/me/transfers` | user | Your refunds and payouts with status: `ready` (waiting for you to withdraw it), `requested` (an admin is checking it), `queued` (approved, on its way) or `sent`. `note` says why a withdrawal was sent back |
| POST | `/v1/me/transfers/withdraw` | user | Riders and drivers. Asks for everything `ready` to go to your saved bank account; an admin approves it first (`requested`), or the server does at once when automatic approval is on (`queued`) -> `{withdrawn_kobo, transfers}`. 409 `bank_account_required` or `nothing_to_withdraw`. Safe to repeat: money leaves `ready` once. Nothing is ever sent without this call |
| POST | `/v1/webhooks/payments` | provider | Bank calls this when a transfer lands |

## Admin

There are two admin titles, `admin` and `super_admin`, kept in `users.admin_role`, apart from the app role in `users.role` (`rider` or `driver`): an admin can also drive. The server reads the caller's
title from the database on every request here, so taking a title away works at
once. Rows marked **super** answer 403 to an admin.

Every action is written to the activity log in the same transaction as the
action itself. The database refuses to change or delete an entry.

Long lists come 50 rows at a time with `next`: send it back as `after` to get
the rows that follow, and stop when it is null. To search, POST to the same path
with `{q, after, status or role}`: the text stays out of URLs that way.

| Method | Path | Notes |
|---|---|---|
| GET | `/v1/admin/checks` | Checks waiting for review, with the person's details |
| GET | `/v1/admin/checks/{id}/files/{name}` | An uploaded image (deleted after review) |
| POST | `/v1/admin/checks/{id}/approve` | |
| POST | `/v1/admin/checks/{id}/reject` | `{note}`, required: tells the person what to fix |
| GET, POST | `/v1/admin/drivers?status=&after=` | Drivers, newest first; with `pending` the longest wait first -> `{drivers, next}`. Search: name, email, phone or plate |
| GET | `/v1/admin/drivers/low-rated` | Drivers under 4.0 with at least 5 ratings from passengers, lowest first |
| POST | `/v1/admin/drivers/{id}/approve` | Also lifts a suspension. 409 if already approved |
| POST | `/v1/admin/drivers/{id}/suspend` | `{reason}`, required, up to 300 characters and kept. They can't publish, and trips already published take no new bookings: they are left out of search and nearby, a request answers 409 `driver_unavailable`, and approving a waiting one answers 403 `driver_suspended`. Seats people already hold stay, and can still be paid for, until an admin cancels them. 409 if already suspended |
| GET, POST | `/v1/admin/trips?status=&after=` | Trips, latest departure first; with `published` the next to leave first -> `{trips, next}`. Search: a place on the way, the driver or the plate |
| GET | `/v1/admin/trips/{id}/bookings` | Everyone on the trip, with status, boarding and no-show details. `admin_refund_kobo` is what they get back if you cancel their booking now, null when it can't be cancelled |
| POST | `/v1/admin/bookings/{id}/cancel` | `{reason, refund_kobo?}`. Takes one passenger off an upcoming trip or one on the road. They are owed everything they paid; the refund waits for them to withdraw it. Passenger and driver are told. Send the refund you showed: 409 `refund_changed` if it is different by now |
| POST | `/v1/admin/bookings/{id}/refund-no-show-fee` | **Super.** Dispute settled for the passenger: the kept fee goes back to them. The driver keeps their payout |
| POST | `/v1/admin/trips/{id}/cancel` | `{reason?}`. Works on upcoming trips and trips on the road. Refunds every paid passenger; the driver is not paid |
| GET | `/v1/admin/routes?days=30` | `days` is 7, 30 (default) or 90, counted in Lagos days with today included; anything else is 400. `busiest`: up to 20 routes by the trip's first and last stop name (case and spaces ignored), most seats booked first, each with `trips` published (not cancelled), `seats` and `paid_bookings` made in the window. `unmet`: up to 20 searches that found no trip, by the names searched (rounded coordinates when a search had no name), with `times` and `latest_date` anyone wanted to travel. `totals`: `searches` and `no_ride`. Built from `route_searches`: places and days only, kept 90 days |
| GET | `/v1/admin/overview` | Dashboard numbers: money, people, trips, 14-day series, latest money in and out, `backup.last_at` (last good nightly backup) |
| GET, POST | `/v1/admin/users?role=&after=` | People, newest first -> `{users, next}`. `role` is `rider`, `driver`, `admin` or `super_admin`; an admin shows as their title, so `role` here is the admin title when there is one and the app role otherwise. With trip count, `blocked` and whether a bank account is saved |
| GET, POST | `/v1/admin/money?after=` | Payments in and transfers out, latest first, with `user_id` -> `{movements, next}`. Search: name, email or phone |
| GET | `/v1/admin/money.csv?from=2026-12-01&to=2026-12-21` | **Super.** The same as a file, oldest first, both days included, Lagos time, amounts in naira. Goes in the log |
| GET, POST | `/v1/admin/activity?after=` | **Super.** What admins did: who, to whom, when, why -> `{activity, next}`. Search: admin, person or reason. `reason` is empty once the person closed their account |
| GET | `/v1/admin/withdrawals` | `{withdrawals, approval}`. Withdrawals waiting for approval, one entry per person: bank account, total, and what each refund or payout is for. `account_number` is null for an admin, who gets `last4`. A payout has `planned_min`, `took_min` and `too_fast` (the trip was done in under half its planned drive time). `hold` is `admin` or `restricted` when automatic approval never applies to the person. `approval` is `{auto, changed_by, changed_at}` |
| PUT | `/v1/admin/withdrawals/approval` | **Super.** `{auto}`. Automatic approval on or off, for withdrawals asked for from then on. These always wait for a person: `too_fast`, sent back before, and people who are blocked, suspended or admins |
| POST | `/v1/admin/withdrawals/{user_id}/approve` | **Super.** `{transfer_ids, account_updated_at}` as listed. Sends them. 409 `withdrawal_changed` if the money or the bank account is no longer what was listed |
| POST | `/v1/admin/withdrawals/{user_id}/send-back` | **Super.** `{transfer_ids, note}`. Back to `ready`; the person sees the note and can ask again |
| POST | `/v1/admin/transfers/{id}/retry` | **Super.** Send a failed transfer again now (failed transfers also retry on their own, see trip-lifecycle.md) |
| POST | `/v1/admin/search` | `{q}`, at least 3 characters: name, email, phone (`0803...` or `+234803...`) or plate number, spaces and dashes ignored -> `{people}`, at most 20. A POST so that names stay out of URLs |
| GET | `/v1/admin/people/{id}` | One person: details, driver and vehicle, checks, trips driven, bookings, money, ratings, blocks and suspensions, `activity` (what admins did that concerns them), bank account (`account_number` for super admins only). A closed account has `deleted_at` and nothing else |
| POST | `/v1/admin/people/{id}/block` | `{reason}`, required. They can't book, publish or become a driver (403 `blocked`), and their published trips take no new bookings, as with a suspension. Bookings stay and they can still withdraw. 409 for an admin |
| POST | `/v1/admin/people/{id}/unblock` | |
| GET | `/v1/admin/admins` | **Super.** `{admins: [{id, email, full_name, role, seen_at}]}` |
| POST | `/v1/admin/admins` | **Super.** `{email, role}`. 404 until they have signed in once; 409 if they are an admin already. A driver can be made an admin: their app role is not changed |
| PUT | `/v1/admin/admins/{id}` | **Super.** `{role}`, with `role: ""` as DELETE. Only the admin title changes; nobody is signed out, because the title is read from the database on every request. 409 for your own role or the last super admin |
| DELETE | `/v1/admin/admins/{id}` | **Super.** Back to an ordinary account, signed out everywhere |
| GET | `/v1/admin/rules` | Commission and refund rules: `{current, history}`, every version newest first, each `{id, commission_pct, no_show_refund_pct, late_cancel: [{within_minutes, refund_pct}], created_by, created_by_name, created_at}`. `created_by` is null for the first one, made from `.env` |
| POST | `/v1/admin/rules` | **Super.** `{commission_pct, no_show_refund_pct, late_cancel}` -> 201 and the new version. Commission 0 to 50, refunds 0 to 100, at most 10 late-cancel steps with different times (1 minute to 30 days) where cancelling earlier never gives back less: else 400. 409 if nothing changed. Applies to bookings made after it: each booking keeps the version it was made under for its payout, late-cancel refund, no-show refund and `late_cancel` list. Logged as `rules.changed` |

When a check or a withdrawal starts waiting, admins hear about it: in browsers
registered as `web` at once, otherwise by email, at most one round every 15
minutes and 50 emails a day. Withdrawals go to super admins only.

To make yourself admin: `UPDATE users SET admin_role = 'super_admin' WHERE email = '...';` (it needs no refresh: the title is read on every request).

## Realtime (WebSocket)

Connect to `GET /v1/ws` with the access token (header, or `?token=` from a browser).

Server -> app events, all shaped `{type, data}`:

| type | to | data |
|---|---|---|
| `booking.requested` | driver | `{trip_id, booking_id}` |
| `booking.approved` | passenger | `{booking_id, pay_by}` |
| `booking.pay_soon` | passenger | `{booking_id, trip_id}`: about 10 minutes left to pay, sent once |
| `booking.declined` / `booking.released` / `booking.expired` | passenger | `{booking_id}` |
| `booking.confirmed` | driver and passenger | `{trip_id, booking_id}` |
| `booking.boarded` | passenger | `{trip_id, booking_id}` |
| `booking.no_show` | passenger | `{trip_id, booking_id}`: the driver is at the stop and reported them missing. Show it loudly; they can still board |
| `booking.cancelled` | the other side | `{booking_id, trip_id}` |
| `check.<kind>_approved` / `check.<kind>_rejected` | whoever sent the check | `{}`: `kind` is `nin`, `licence` or `vehicle`. Read `/v1/verification` for the reason |
| `driver.approved` | driver | `{}`: the last check passed and they can publish. Sent instead of that check's own event |
| `withdrawal.sent` / `withdrawal.sent_back` | whoever withdrew | `{}`: read `/v1/me/transfers` |
| `trip.started` / `trip.completed` | confirmed passengers (completed: boarded ones; the driver too when the system completed it) | `{trip_id}` |
| `trip.cancelled` | passengers with bookings; the driver too when support or the system cancelled | `{trip_id, reason}`. Also sent to a paid passenger who wasn't picked up when the trip completes (reason `not picked up`) |
| `trip.location` | confirmed passengers | `{trip_id, lat, lng, at}`: `at` is when the server got the position (RFC 3339). `GET /v1/trips/{id}` gives the latest one as `location` with the same fields |

App -> server (drivers only): `{"type": "location", "lat": 7.80, "lng": 6.74}` every ~5 seconds while a trip is in progress.

If the socket drops, reconnect and re-fetch the trip over REST. Events are not replayed.
A 401 on the handshake means the access token ran out: refresh it and connect again.
No `trip.location` for a while means the driver's phone went quiet: show the position as old, not live.
