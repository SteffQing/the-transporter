# Trips and bookings

The Transporter is planned-trip sharing: drivers publish trips they're
already making, passengers book seats on part or all of the route.

## Publishing a trip

Drivers don't list stops. A driver picks where they are leaving from and
where they are going to (each with coordinates), a departure time, seats (up
to their vehicle's passenger seats), a contribution per seat for the whole
route and an approval mode. The departure must be at least 30 minutes from now
and at most 30 days ahead. Trips run in daylight: they leave between 6 AM and
6 PM Lagos time and must arrive by 8 PM, so a long drive has to leave earlier
(night trips aren't supported). The API plans the driving route between origin and
destination with the routing provider and stores it with the trip; the origin
and destination are the trip's two stops, and arrival time is the drive time
the router reports. (Trips published before routes were stored keep their
stops as timetable anchors; their route is planned the first time they are
searched.)

- **Approval mode:** every trip is either `manual` (the driver approves each
  request) or `auto` (a request is approved straight away, the seat is held
  and the passenger can pay immediately, with the same payment window).
- Passengers board and alight along the driver's route, not only at the
  trip's stops: the **no-detour rule** is enforced by riders meeting the car on
  the road it was already taking. Trip search projects the passenger's picked
  origin and destination onto each trip's route: the origin must be within the
  pickup radius (`search_radius_km`, default 10 km, up to 30) of the route and the
  destination within 25 km, with the destination further along the route and
  the pickup still ahead. So Zariagi → Lapai finds a Kabba → Minna trip (board
  on the route near Zariagi, get off where the route passes Lapai), while a
  destination well off the route (Suleja, Abaji) does not match.
- The contribution is capped at `MAX_KOBO_PER_KM` (default N150/km per seat)
  to keep it cost-sharing, not a commercial fare.
- Publishing needs: privacy notice accepted, a vehicle (a driver has exactly
  one; deleting it withdraws its papers), and identity, licence and vehicle
  checks approved.

## Segment price and seats

Positions are metres along the trip's road route from its start (0 = origin,
the trip's total distance at the end). A passenger riding from `board_m` to
`alight_m` pays `contribution x (alight_m - board_m) / total distance` per
seat, rounded up to N50. Riding the whole route costs exactly the contribution.
The time at any position is interpolated between the surrounding stops by
distance.

Seats are counted along the route: a booking occupies its seat from the metre
the passenger boards to the metre they get off. Someone getting off frees
their seat for anyone boarding after that point. "Seats left" is the smallest
count at any point of the passenger's stretch.

There is no fixed limit on seats per booking, so a family or a group books once.
The limit is the trip's own seats, which can't be more than the driver's
registered vehicle has. Each vehicle type has a seat limit (`drivers.SeatLimit`).

## Booking states

```
pending --approve--> approved --pay--> confirmed --boarded, trip completes--> completed
   |                    |                  |
   | decline            | not paid in      | cancel (passenger, driver, support),
   v                    v time             v trip never started, or not picked up
declined             released          cancelled -> full refund

confirmed --driver reports no-show, trip completes--> no_show -> part refund

pending when the car reaches the pickup stop -> expired
```

| State | Shown to passenger as | Seat held? |
|---|---|---|
| pending | Pending approval | No |
| approved | Approved: pay to confirm (by `pay_by`) | Yes |
| confirmed | Confirmed (with 4-digit boarding code), then On board once the driver enters it | Yes |
| released | Seat released | No |
| declined / expired | Not approved / Expired | No |
| cancelled | Cancelled, refund ready to withdraw | No |
| completed | Completed (rate your driver) | |

- Booking needs only the privacy notice accepted. The identity check is
  optional for passengers: doing it shows a "verified" badge to drivers
  (`passenger_verified` on each request), who decide whom to approve.
  Drivers must pass every check (NIN, licence, vehicle) before publishing.
- The payment window is `PAY_WINDOW` (default 30 minutes), never past the pickup time.
- Approvals lock the trip row, so two approvals can't take the last seat.
- Every status change is conditional on the current status, so races resolve
  cleanly: the loser gets a 409 and should refresh.

## Money

No wallets: money can't be spent or kept in the app. Riders and drivers save a
bank account in their own name in Profile (checked by the bank's name enquiry)
and withdraw what they are owed with a button. **Nothing is sent by itself.**
A refund or payout below is owed at once and waits as "ready" until they do.

1. **Pay:** `POST /v1/bookings/{id}/pay` returns a Kuda account number made
   for that booking, the amount, what has arrived so far, and the deadline
   (`pay_by`). The passenger transfers from any bank app.
2. **One transfer, the full amount.** The account is created as
   non-flexible (`isFlexiblePayment: false`), and the app should say "send
   exactly this amount, once". When the amount arrives the seat is
   confirmed. Kuda's guides don't say what it does with a wrong amount on
   such an account, so nothing depends on it: if a short transfer gets
   through it is held and owed back when the payment window
   ends (or counted, if the rest arrives in time), and anything over is
   refunded straight away. Nobody refunds by hand. Duplicate webhooks are
   ignored.
3. **Not fully paid by the deadline (or cancelled first):** the account is
   closed and whatever arrived is refunded. Money that lands after that is
   refunded too.
4. **Trip completes:** one payout to the driver for the whole trip: the fare
   of every passenger who boarded, minus `COMMISSION_PCT`. A paid passenger
   who was never picked up is refunded instead. A reported no-show gets
   `NO_SHOW_REFUND_PCT` back (default 50%); the kept part is split between
   driver and platform like a fare.
5. **Paid booking cancelled by the driver, support, or with the whole trip:**
   the full fare is refunded.
6. **Paid booking cancelled by the passenger:** refunded in full, unless
   `LATE_CANCEL_REFUND` sets late rules. "24h:75,2h:50" gives back 75% when
   pickup is less than 24 hours away and 50% under 2 hours. It is empty by
   default. The kept part is shared with the driver like a fare when the trip
   completes, and goes back to the passenger if the trip never runs.

Every 2 minutes the API also asks Kuda what each open account has received,
so a payment whose webhook never arrived is still caught. That check and the
webhooks report the same money, so they are never added together: what
counts is the larger of "sum of webhook deposits" and "total Kuda reports".

Refunds and payouts are written in the same transaction as the booking change.
Withdrawing (`POST /v1/me/transfers/withdraw`) asks for everything that is ready,
once ("requested"). **An admin checks every withdrawal by hand** (admin >
Withdrawals) and approves it or sends it back with a reason, unless a super
admin has switched on automatic approval there. Then the server approves new
ones at once, except: a trip completed in under half its planned drive time,
anything an admin sent back before, and people who are blocked, suspended or
admins. Those still wait for a person. Changing the bank
account cancels an approval that hasn't reached the bank. Once approved, a worker sends it with our own unique reference, so a
bank outage delays money but never loses or doubles it. A transfer the bank
accepted but hasn't finished is checked with a status query, never resent
under a new reference. Only when the bank says a transfer finally failed does
the next try get a new one, because the bank turns away a reference it has seen.
A bank reply we don't recognise counts as unfinished; after a day without a
final answer the overview tells super admins to look in Kuda. A failed transfer waits before each new try (1 minute,
then 5, 15, 1 hour, 3, 6 and 12 hours), so a bank outage clears on its own;
after 8 tries (about a day) it waits for an admin retry.

## Running the trip

- **Start** (from 2 hours before departure): unanswered requests expire,
  unpaid approvals are released, confirmed passengers get live tracking.
- **Boarding:** at pickup the passenger shows their 4-digit code and the
  driver enters it (`POST /v1/bookings/{id}/board`). That is the proof of
  pickup, so the driver never sees the code in the app. Five wrong codes lock
  that booking; support settles it.
- **Live tracking:** the driver app streams location over the WebSocket;
  confirmed passengers receive `trip.location` events. Only the latest point
  is held in memory; location is never written to the database.
- **No-show:** if a paid passenger isn't at the stop, the driver reports it
  (`POST /v1/bookings/{id}/no-show`). To stop drivers skipping people for
  the fee, it only works from 10 minutes after the planned pickup time and
  with the driver's live location within 300 m of the stop. The passenger
  is told at once and can still board, which cancels the report. Support
  can refund the fee after a dispute (admin > Trips > Bookings).
- **Complete:** boarded bookings complete and the driver's payout is queued.
  Reported no-shows are settled as above. Confirmed passengers who were
  neither boarded nor reported are cancelled ("not picked up") and refunded
  in full.
- **Support can cancel** any upcoming or in-progress trip, or one booking on
  it, from the admin dashboard: whoever paid is refunded in full and the driver
  isn't paid for them.
- **A suspended or blocked driver's trips take no new bookings.** They leave
  search and nearby, new requests are refused and waiting ones can't be
  approved. Seats people already hold carry on, payment included, until support
  cancels them. Lifting it opens the trips again.
- **Ratings:** after completion, passenger and driver rate each other (1 to 5).

## Background rules

A worker inside the API runs every 30 seconds:

- releases unpaid approvals past `pay_by`
- expires requests whose pickup time has passed
- **cancels a trip the driver hasn't started 1 hour after departure** and
  refunds everyone, so a no-show driver never holds passengers' money
- **completes a trip still in progress 6 hours after its last stop's planned
  time**, by the same rule as the driver completing it (boarded passengers
  pay, the rest are refunded)
