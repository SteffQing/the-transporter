# Trip lifecycle

```
             accept            arrive               start             complete
requested ----------> matched ---------> driver_arrived ---------> in_progress ----------> completed
    |                    |                     |
    | cancel             | cancel              | cancel
    v                    v                     v
                       cancelled
```

Defined in `backend/internal/trip/state.go`. Anything not drawn above is rejected.

| Who | Can cancel when |
|---|---|
| Rider | requested, matched, driver_arrived |
| Driver | matched, driver_arrived (e.g. rider no-show) |
| System | requested, when no driver is found |

Once the rider is on board (`in_progress`) the trip can only be completed.

## Matching (v1)

1. Rider requests. Wallet trips need enough balance up front.
2. The trip is offered to the **nearest free driver** within `MATCH_RADIUS_KM` of the pickup point.
3. That driver has `OFFER_TIMEOUT` (20s) to accept. During the offer they get nothing else.
4. Decline or timeout: next nearest driver who hasn't been tried.
5. No one left: the trip is cancelled with "no drivers available nearby".

## Payment

- **Wallet:** at `complete`, in the same database transaction, the rider is
  debited the fare and the driver credited the fare minus `COMMISSION_PCT`.
- **Cash:** driver collects. Tracking the commission drivers owe on cash trips is a TODO.

## Safety rule worth knowing

Every status change is a conditional update (`... WHERE status = <expected>`),
so two things happening at once (rider cancels as driver accepts) can never
both succeed. The loser gets a 409 and should refresh.
