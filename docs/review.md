# Things to review

Rules that were chosen or changed while fixing bugs (November 2026). Each
one works and is tested, but each is also a product decision, so read them
when you get into the code and change what you disagree with.

For each: what was wrong, what happens now, where it lives, what to decide.

## 1. Payments counted twice

**Was:** we learn about a payment two ways, Kuda's webhook and a status
check (TSQ) we run every 2 minutes on open payments. Both report the same
money and we added them together. A passenger who sent half could get a
confirmed seat; one who paid in full could get a refund and keep the seat.

**Now:** the two are stored apart (`payment_receipts` for webhooks,
`payments.tsq_kobo` for the status check) and the amount that counts is the
larger of the two totals, never their sum. One function, `settle`, deals
with whatever is new, once.

**Why not trust webhooks alone:** Kuda's own guide says webhooks are
notifications, can be delayed or duplicated, and that important outcomes
should be confirmed with TSQ. They are checked by a username and password
header only, with no signature. So the status check stays as the safety net.

**Where:** `backend/internal/money/money.go` (`Deposit`, `statusCheck`,
`settle`, `reconcile`). Tests: `money_db_test.go`.

**Decide:**
- `isFlexiblePayment` is now `false` (in `payment/kuda.go`): the passenger
  sends the full amount once. Kuda's guides don't say what happens to a
  wrong amount on such an account (bounced back to the sender, or accepted).
  **Find out in the sandbox:** send less than the amount and watch the
  `KUDA_DEBUG=1` logs. Either way no one refunds by hand: if Kuda bounces
  it we never see it; if it gets through we hold it and refund it when the
  payment window ends.
- Only open payments are status-checked. Money that lands on a closed
  account is refunded when its webhook arrives; if that webhook never comes
  it shows up only in the Kuda dashboard.

## 2. Transfer retries

**Was:** a failed refund or payout was retried immediately, so all 5
attempts were used within seconds. A short Kuda outage left every transfer
waiting for a manual retry.

**Now:** each failure waits longer before the next try: 1 minute, 5, 15,
1 hour, 3, 6, then 12 hours. After 8 tries (about a day) it waits for
"Retry" in the admin dashboard. A saved bank account that can't be read
counts as a failure instead of blocking the queue.

**Where:** `money.go` (`retryAfter`, `MaxAttempts`, `sendOne`,
`checkPending`). Column `transfers.next_attempt_at`.

**Decide:** whether a day of automatic retries is right, and whether you
want to be told (email, Sentry) when a transfer runs out of tries. Today it
only appears on the admin overview.

## 3. Stuck trips

**Was:** if a driver never started a trip, or started and never completed
it, passengers' money stayed held with no way out.

**Now:** the worker (every 30 seconds) does two things.
- Not started 1 hour after departure: trip cancelled, everyone refunded,
  driver and passengers told.
- Still in progress 6 hours after the last stop's planned time: trip
  completed by the same rule as the driver completing it (see boarding).

Support can also cancel any upcoming or in-progress trip from the admin
Trips page: full refunds, no payout.

**Where:** `backend/internal/trip/worker.go` (`startGrace`, `completeGrace`,
`sweepTrips`), `trips.go` (`cancelTx`, `completeTx`, `AdminCancelTrip`).

**Decide:**
- The two time limits. Six hours is long for a Lokoja trip and short for
  Lokoja to Lagos; it could depend on trip length.
- A driver whose trip is auto-cancelled faces no consequence yet (no
  strike, no rating effect).
- Passengers can't cancel once a trip has started. If the driver starts and
  never picks them up, they are refunded when the trip ends, not before.

## 4. Boarding code

**Was:** every booking had a 4-digit code that nothing checked, and the
driver could read it in the app. A driver could complete a trip nobody
boarded and be paid.

**Now:** at pickup the passenger shows the code and the driver enters it
(`POST /v1/bookings/{id}/board`). The driver never receives the code. When
the trip completes, only boarded passengers pay the driver; a paid
passenger who wasn't boarded is cancelled as "not picked up" and refunded.
Five wrong codes lock that booking until support steps in.

**Where:** `backend/internal/trip/bookings.go` (`Board`), `trips.go`
(`completeTx`). Columns `bookings.boarded_at`, `board_attempts`.

**Decide:**
- A passenger who doesn't show up is covered in section 5.
- A passenger could ride and refuse to give the code. The driver's only
  defence is not to move until it's entered; the driver app must make that
  obvious and warn before completing with unboarded passengers.
- There is no admin button to board someone or clear a lock; it needs a
  database edit for now.

## 5. No-show passengers

**Was:** a paid passenger who didn't turn up got a full refund and the
driver lost the seat.

**Now:** the driver reports the no-show from the stop
(`POST /v1/bookings/{id}/no-show`). When the trip ends that passenger gets
50% back and the other 50% is shared like a fare (driver 95%, platform 5% at the default `COMMISSION_PCT`).
To stop drivers skipping people for the fee, a report is only accepted 10
minutes after the planned pickup time and with the driver's live location
within 300 m of the stop. The passenger is told immediately and can still
board, which cancels the report. Not boarded and not reported is still a
full refund. Support can return the fee after a dispute from
admin > Trips > Bookings.

**Where:** `backend/internal/trip/bookings.go` (`NoShow`, `noShowWait`,
`noShowRadiusM`, `AdminRefundNoShowFee`), `trips.go` (`completeTx`),
`pricing.go` (`NoShowSplit`). Setting: `NO_SHOW_REFUND_PCT`.

**Decide:**
- The split (50%), the wait (10 minutes) and the distance (300 m).
- When support refunds a fee, the driver keeps their share, so the platform
  pays it. Fine while disputes are rare; revisit if drivers abuse reports.
- The location check uses the last point the driver's app sent, which lives
  in memory only. Right after an API restart a report is refused until the
  app sends its next point (a few seconds).
- A late driver can report a passenger who waited and left. The 10 minutes
  count from the planned time, not from when the driver arrived.

## 6. Identity checks: optional for passengers

**Was:** nobody could book without a verified NIN.

**Now:** passengers book with no identity check (the BlaBlaCar approach).
Verifying is optional and shows a badge to drivers, who approve every
request by hand anyway. Drivers still need NIN, licence and vehicle checks
before they can publish.

**Where:** `backend/internal/verification/gate.go` (`CanBook`),
`trip/bookings.go` (`passenger_verified`).

**Decide:**
- Whether drivers get a per-trip "verified passengers only" switch.
- An unverified passenger is only an email address and a bank transfer. If
  something happens on a trip, the bank account that paid is the lead.
- Whether insurers (MyCover.ai, Curacel) require verified passengers for
  cover; if so, make it required for insured trips only.

## Backups

Built: `deploy/backup/`, guide in `docs/backups.md`. Tested here against a
local folder (dump, encrypt, upload, prune, restore), not against a real R2
bucket. The first run on the server is the real test.

## Not verified yet

- Kuda field names are read from their guides, not from a live run. First
  sandbox run: set `KUDA_DEBUG=1` and compare the logs.
- `go.sum` isn't committed. Run `go mod tidy && go build ./...` in
  `backend/` once and commit it.
- The CI workflow fails to start on GitHub; the Actions tab says why.
