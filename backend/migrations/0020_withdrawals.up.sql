-- Refunds and payouts are no longer sent by themselves: they wait as 'ready'
-- until the person withdraws them. Nothing is created as 'needs_account' any
-- more; what was waiting for bank details now waits to be withdrawn. Transfers
-- already queued carry on.
ALTER TABLE transfers DROP CONSTRAINT IF EXISTS transfers_status_check;
ALTER TABLE transfers ADD CONSTRAINT transfers_status_check
    CHECK (status IN ('ready', 'queued', 'pending', 'sent', 'failed', 'needs_account'));
UPDATE transfers SET status = 'ready' WHERE status = 'needs_account';
CREATE INDEX transfers_ready_idx ON transfers (user_id) WHERE status = 'ready';
