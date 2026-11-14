# Trips and bookings

The Transporter is planned-trip sharing: drivers publish trips they're
already making, passengers book seats on part or all of the route.

## Publishing a trip

A driver picks, in order, 2 to 8 approved pickup points (start, stops, end),
a departure time, a time offset for each stop, seats (up to their vehicle's
passenger seats) and a contribution per seat for the whole route.

- Passengers can only board and alight at those stops. That's how the
  **no-detour rule** is enforced: the driver never goes anywhere unplanned.
- The contribution is capped at `MAX_KOBO_PER_KM` (default N150/km per seat)
  to keep it cost-sharing, not a commercial fare.
- Publishing needs: privacy notice accepted, identity, licence and vehicle checks approved.

## Segment price and seats

Stops have a road distance from the start. A passenger riding from stop A
to stop B pays `contribution x (distance A to B / total distance)` per seat,
rounded up to N50. Riding the whole route costs exactly the contribution.

Seats are counted per **segment** (the stretch between two consecutive
stops). Someone getting off at stop 2 frees their seat for someone boarding
at stop 2. "Seats left" is the smallest count across the passenger's segments.

## Booking states

```
pending --approve--> approved --pay--> confirmed --trip completes--> completed
   |                    |                  |
   | decline            | not paid in      | cancel (passenger or driver)
   v                    v time             v   -> full refund
declined             released          cancelled

pending when the car reaches the pickup stop -> expired
```

| State | Shown to passenger as | Seat held? |
|---|---|---|
| pending | Pending approval | No |
| approved | Approved: pay to confirm (by `pay_by`) | Yes |
| confirmed | Confirmed (with 4-digit boarding code) | Yes |
| released | Seat released | No |
| declined / expired | Not approved / Expired | No |
| cancelled | Cancelled, refund on the way | No |
| completed | Completed (rate your driver) | |

- Booking needs: privacy notice accepted and identity verified.
- The payment window is `PAY_WINDOW` (default 30 minutes), never past the pickup time.
- Approvals lock the trip row, so two approvals can't take the last seat.
- Every status change is conditional on the current status, so races resolve
  cleanly: the loser gets a 409 and should refresh.

## Money

1. **Pay:** the fare leaves the passenger's wallet and we hold it.
2. **Trip completes:** the driver is credited the fare minus `COMMISSION_PCT`.
3. **Cancelled (by either side, or the whole trip):** full refund to the wallet.
   Late-cancellation rules are still to be decided.

## Running the trip

- **Start** (from 2 hours before departure): unanswered requests expire,
  unpaid approvals are released, confirmed passengers get live tracking.
- **Live tracking:** the driver app streams location over the WebSocket;
  confirmed passengers receive `trip.location` events.
- **Complete:** confirmed bookings complete and the driver is paid.
- **Ratings:** after completion, passenger and driver rate each other (1 to 5).

## Background rules

A worker inside the API runs every 30 seconds: releases unpaid approvals
past `pay_by`, and expires requests whose pickup time has passed.
