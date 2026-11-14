ALTER TABLE transfers DROP CONSTRAINT IF EXISTS transfers_status_check;
ALTER TABLE transfers ADD CONSTRAINT transfers_status_check CHECK (status IN ('queued', 'sent', 'failed', 'needs_account'));
DROP TABLE IF EXISTS payment_receipts;
DROP INDEX IF EXISTS payments_account_idx;
DROP INDEX IF EXISTS payments_open_account_idx;
ALTER TABLE payments DROP COLUMN IF EXISTS closed_at, DROP COLUMN IF EXISTS checked_at;
ALTER TABLE payments DROP CONSTRAINT IF EXISTS payments_status_check;
ALTER TABLE payments ADD COLUMN provider_txn text UNIQUE;
