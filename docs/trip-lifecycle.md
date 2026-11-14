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

- Booking needs: privacy notice accepted, identity verified, and a bank account on file (for refunds).
- The payment window is `PAY_WINDOW` (default 30 minutes), never past the pickup time.
- Approvals lock the trip row, so two approvals can't take the last seat.
- Every status change is conditional on the current status, so races resolve
  cleanly: the loser gets a 409 and should refresh.

## Money

No wallets and no balances. Everyone adds a bank account during onboarding,
checked by the bank's name enquiry against their own name.

1. **Pay:** `POST /v1/bookings/{id}/pay` returns a one-off account number for
   that booking and the exact amount, open until `pay_by`. The passenger
   transfers from any bank app. The bank's webhook confirms the seat.
2. **Too late or wrong amount:** the booking isn't confirmed and the money is
   refunded automatically. A duplicate webhook is ignored.
3. **Trip completes:** one payout to the driver for the whole trip: every
   booking's fare minus `COMMISSION_PCT`.
4. **Cancelled after payment (either side, or the whole trip):** full refund
   to the passenger's bank account. Late-cancellation rules are still to be decided.

Refunds and payouts are queued in the same transaction as the booking change
and sent by a worker every 30 seconds with our own unique reference, so a
bank outage delays money but never loses or doubles it. After 5 failed
attempts a transfer waits for an admin to retry it.

## Running the trip

- **Start** (from 2 hours before departure): unanswered requests expire,
  unpaid approvals are released, confirmed passengers get live tracking.
- **Live tracking:** the driver app streams location over the WebSocket;
  confirmed passengers receive `trip.location` events. Only the latest point
  is held in memory; location is never written to the database.
- **Complete:** confirmed bookings complete and the driver's payout is queued.
- **Ratings:** after completion, passenger and driver rate each other (1 to 5).

## Background rules

A worker inside the API runs every 30 seconds: releases unpaid approvals
past `pay_by`, and expires requests whose pickup time has passed.
