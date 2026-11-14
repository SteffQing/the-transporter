-- Collections now use Kuda's flexible dynamic accounts: several transfers can
-- add up to the booking amount. Each inbound transfer is a receipt.
-- Kuda reuses expired account numbers, so an account number is unique only
-- among open (awaiting) payments.
ALTER TABLE payments DROP CONSTRAINT IF EXISTS payments_account_number_key;
ALTER TABLE payments DROP CONSTRAINT IF EXISTS payments_provider_txn_key;
ALTER TABLE payments DROP COLUMN IF EXISTS provider_txn;
ALTER TABLE payments DROP CONSTRAINT IF EXISTS payments_status_check;
UPDATE payments SET status = 'closed' WHERE status = 'late';
ALTER TABLE payments ADD CONSTRAINT payments_status_check CHECK (status IN ('awaiting', 'paid', 'closed'));
UPDATE payments SET received_kobo = 0 WHERE received_kobo IS NULL;
ALTER TABLE payments ALTER COLUMN received_kobo SET DEFAULT 0, ALTER COLUMN received_kobo SET NOT NULL;
ALTER TABLE payments ADD COLUMN closed_at timestamptz;
CREATE UNIQUE INDEX payments_open_account_idx ON payments (account_number) WHERE status = 'awaiting';
CREATE INDEX payments_account_idx ON payments (account_number, created_at DESC);

CREATE TABLE payment_receipts (
    id           bigserial PRIMARY KEY,
    payment_id   bigint NOT NULL REFERENCES payments(id),
    txn_id       text NOT NULL UNIQUE, -- bank's transaction reference: duplicate webhooks are no-ops
    amount_kobo  bigint NOT NULL CHECK (amount_kobo > 0),
    received_at  timestamptz NOT NULL DEFAULT now()
);

-- A transfer the bank accepted but hasn't finished (codes 01, 91): checked
-- again with a status query, never resent with a new reference.
ALTER TABLE transfers DROP CONSTRAINT IF EXISTS transfers_status_check;
ALTER TABLE transfers ADD CONSTRAINT transfers_status_check
    CHECK (status IN ('queued', 'pending', 'sent', 'failed', 'needs_account'));

-- When we last asked the bank about this payment (catches missed webhooks).
ALTER TABLE payments ADD COLUMN checked_at timestamptz;
