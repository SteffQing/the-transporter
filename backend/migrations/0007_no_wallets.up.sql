-- No wallets, no balances. Money moves per booking:
--   passenger -> a one-off collection account for that booking (payments)
--   us -> passenger bank account on cancellation (transfers, kind refund)
--   us -> driver bank account after the trip (transfers, kind payout)
DROP TABLE IF EXISTS ledger_entries;
DROP TABLE IF EXISTS wallets;
DROP TABLE IF EXISTS virtual_accounts;

-- Where refunds and payouts go. Everyone adds one during onboarding.
-- account_number is encrypted at rest; last4 is for display.
CREATE TABLE bank_accounts (
    user_id         uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    bank_code       text NOT NULL,
    bank_name       text NOT NULL,
    account_enc     bytea NOT NULL,
    last4           text NOT NULL,
    account_name    text NOT NULL, -- as the bank returned it on name enquiry
    created_at      timestamptz NOT NULL DEFAULT now(),
    updated_at      timestamptz NOT NULL DEFAULT now()
);

-- One collection account per approved booking, for the exact amount.
CREATE TABLE payments (
    id              bigserial PRIMARY KEY,
    booking_id      uuid NOT NULL UNIQUE REFERENCES bookings(id),
    provider        text NOT NULL,
    provider_ref    text NOT NULL,
    account_number  text NOT NULL UNIQUE,
    account_name    text NOT NULL,
    bank_name       text NOT NULL,
    amount_kobo     bigint NOT NULL CHECK (amount_kobo > 0),
    expires_at      timestamptz NOT NULL,
    status          text NOT NULL DEFAULT 'awaiting' CHECK (status IN ('awaiting', 'paid', 'late')),
    received_kobo   bigint,
    provider_txn    text UNIQUE, -- the inbound transfer's id; makes webhooks idempotent
    paid_at         timestamptz,
    created_at      timestamptz NOT NULL DEFAULT now()
);

-- Outbound transfers. A worker sends anything queued.
CREATE TABLE transfers (
    id              bigserial PRIMARY KEY,
    kind            text NOT NULL CHECK (kind IN ('refund', 'payout')),
    user_id         uuid NOT NULL REFERENCES users(id),
    booking_id      uuid REFERENCES bookings(id),
    trip_id         uuid REFERENCES trips(id),
    amount_kobo     bigint NOT NULL CHECK (amount_kobo > 0),
    reference       text NOT NULL UNIQUE, -- ours; sent to the provider so retries never double-pay
    status          text NOT NULL DEFAULT 'queued' CHECK (status IN ('queued', 'sent', 'failed', 'needs_account')),
    provider_ref    text,
    attempts        int NOT NULL DEFAULT 0,
    last_error      text,
    created_at      timestamptz NOT NULL DEFAULT now(),
    sent_at         timestamptz
);
CREATE INDEX transfers_pending_idx ON transfers (status) WHERE status IN ('queued', 'failed');

-- NIN, encrypted. nin_hash (keyed HMAC) stops one NIN opening many accounts
-- without us having to decrypt anything to check.
ALTER TABLE users ADD COLUMN nin_enc bytea, ADD COLUMN nin_hash bytea UNIQUE;
