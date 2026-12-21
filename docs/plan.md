# Plan: from design to working flows

Yes, the design language is settled. Home, Search, Trips, On the road and first launch now share one look, so new screens reuse it. I'd use the lab again only for the payment screen.

**Goal:** a rider can join, find a ride, book it, pay and travel, and a driver can get approved, publish, drive and get paid, all in the app.

## 1. Build what you approved (done 21 December)
- **Search:** map with numbered pins, no vehicles, date or seats. Its button returns to Home. Riders and drivers share it.
- **First launch B:** splash opening onto the road trip, new passkey art, then straight to Home. Both "Done" screens go.
- **Driver checklist on Home:** shows what is left before the first trip.
- Write the design language into `DESIGN.md` and update the onboarding doc.

## 2. Book and pay (the biggest gap)
- **Trip details, then Ask for a seat**, or Book when the driver accepts automatically.
- **Pay by bank transfer, the only payment method:** account number, exact amount, countdown, then "Seat confirmed". I'll show you this screen in the lab first.
- **Cancel a booking**, with what happens to your money made clear.
- **No fixed seat limit per booking.** The limit is the trip's seats, which come from the vehicle the driver registered (car 4, SUV or minivan 7, minibus 18, bus 60).
- The server already supports the rest.

## 3. Let drivers go live (built 21 December, not tried on a phone yet)
- **Licence and vehicle papers:** photo uploads with "being checked", "approved" and "fix this" states. Without them, no driver can publish from the app alone.
- **Bank details and money history** in Profile. Riders and drivers withdraw refunds and payouts with a button; nothing is sent by itself.

## 4. Finish the edges
- **Ratings** after a trip, which needs a small server change so nobody is asked twice.
- **Vehicle type and refund status** from the server, so minibuses look right and cancelled trips say what was refunded.
- **Phone notifications** for approvals and payment deadlines. The groundwork starts now, alongside step 1. You create the Firebase account.

## 5. Try it for real
- Update the live server, including the group booking change. I'll ask you before touching it.
- One full trip on two real phones with test payments, then fix what we find.

## How I'll work
- Several Sonnet helpers build at the same time, each in its own copy of the code, in the order above. All work goes to `main` with tests, and I check it against the lab.
- A test build for you to try after each step.
- The lab files are deleted once steps 1 and 2 are built and the art is saved in the project.

## Decided on 21 December
- Start with steps 1 and 2 and the server work together, then 3, 4 and 5.
- Bank transfer only. No fixed seat limit.
- Two approval methods, chosen by the driver: manual (default) and automatic.
- Payment screen: A, the ticket.
