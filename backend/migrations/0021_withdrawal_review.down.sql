ALTER TABLE bookings DROP COLUMN IF EXISTS cancel_fee_kobo;
DROP INDEX IF EXISTS transfers_requested_idx;
-- The old code would send these without a check, so they go back to the person.
UPDATE transfers SET status = 'ready' WHERE status = 'requested';
ALTER TABLE transfers
    ALTER COLUMN status SET DEFAULT 'queued',
    DROP COLUMN IF EXISTS requested_at,
    DROP COLUMN IF EXISTS approved_at,
    DROP COLUMN IF EXISTS approved_by,
    DROP COLUMN IF EXISTS review_note;
ALTER TABLE transfers DROP CONSTRAINT IF EXISTS transfers_status_check;
ALTER TABLE transfers ADD CONSTRAINT transfers_status_check
    CHECK (status IN ('ready', 'queued', 'pending', 'sent', 'failed', 'needs_account'));
