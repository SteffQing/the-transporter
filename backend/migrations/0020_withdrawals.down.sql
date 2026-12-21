DROP INDEX IF EXISTS transfers_ready_idx;
-- The old code releases these when bank details are saved, or at once if there are some.
UPDATE transfers t SET status = CASE WHEN EXISTS (SELECT 1 FROM bank_accounts b WHERE b.user_id = t.user_id)
    THEN 'queued' ELSE 'needs_account' END WHERE status = 'ready';
ALTER TABLE transfers DROP CONSTRAINT IF EXISTS transfers_status_check;
ALTER TABLE transfers ADD CONSTRAINT transfers_status_check
    CHECK (status IN ('queued', 'pending', 'sent', 'failed', 'needs_account'));
