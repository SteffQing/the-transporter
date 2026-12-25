# Going live with Kuda

The code is written against Kuda's guides (business-support.kuda.com, read on
25 December 2026) and tested against a stand-in for Kuda. **It has never spoken
to the real Kuda.** Steps 2 and 3 are where we find out what their guides leave out.

## 1. Get the account and keys

- A **Full Business account at Tier 3.** Limits from Kuda's help pages:

  | | Tier 1 | Tier 2 | Tier 3 |
  |---|---|---|---|
  | Most you can hold | ₦300,000 | ₦500,000 | no limit |
  | Most you can receive at a time | ₦50,000 | ₦100,000 | no limit |
  | Most you can send at a time | ₦50,000 | ₦100,000 | ₦5 million by default |

- Business API > API Keys: generate a key. It is shown once. Test and live keys differ.
- Business API > Settings > Webhooks > **Transactions** (the page opens on Bills):
  the URL `https://<api address>/v1/webhooks/payments`, a username, and a password
  of at most 25 characters that is not your Kuda login password. It must be a public address.

Put them in `backend/.env`:

```
KUDA_BASE_URL=https://kuda-openapi-uat.kudabank.com/v2.1
KUDA_EMAIL=            # the Kuda Business login email
KUDA_API_KEY=
KUDA_ACCOUNT_NUMBER=   # the main business account: money comes in and goes out here
KUDA_WEBHOOK_USERNAME=
KUDA_WEBHOOK_PASSWORD=
KUDA_DEBUG=1           # logs Kuda's raw replies; ignored in prod
```

## 2. Try the keys

`make kuda-check` in `backend/` (or `go run ./cmd/kuda-check`). It signs in, reads
the bank list and the balance, and says whose account it is. It moves no money.

## 3. Test with test keys

Set `PAYMENT_PROVIDER=kuda` and use a **new database**. Bank accounts saved with
the mock have bank codes Kuda doesn't know. Kuda also refuses to pay them, on
purpose: their names were never checked.

Do these and read the `kuda response` and `kuda webhook` log lines:

- [ ] Pay a booking the exact amount. Seat confirmed? Is `amount` in the webhook what
      the passenger sent, or less Kuda's fee? What unit is `originalAmount`?
- [ ] Pay one with the webhook URL switched off. The status check should confirm it
      within about 2 minutes. If `totalAmountReceived` is after the fee, it will stay
      a little short and `CollectionReceived` needs a change.
- [ ] Send too little, then too much. Bounced, or accepted?
- [ ] Withdraw to a real bank and to a Kuda account.
- [ ] Withdraw with the Kuda account empty (code 51), add money, and let it retry.
- [ ] Ask Kuda which codes the status query returns for failed and reversed transfers,
      and whether a reversal webhook carries our `clientRequestRef`.

Then ask Kuda for their UAT sign-off; they require it before going live.

## 4. Go live

- [ ] Change the trade name from the dummy one; passengers see it on the account they pay into.
- [ ] Switch on Go Live, generate a **live** key, set the webhook again.
- [ ] `KUDA_BASE_URL=https://kuda-openapi.kuda.com/v2.1`, `KUDA_DEBUG=0`, a database without test data.
- [ ] `make kuda-check`, then one small real booking and withdrawal, with automatic approval off.

## What it costs

Kuda's price page (22 September 2026): 0.3% of each payment received, at most ₦80.
₦15 for each transfer to another bank, free to a Kuda account. We pay both out of our
commission. On a ₦5,000 seat, 5% is ₦250 and the fees are about ₦30.

Refunds are paid in full, so a refunded booking costs us both fees. The Kuda account
therefore needs a little money of its own, or the last withdrawal will fail with
"insufficient balance" and wait for a retry.
