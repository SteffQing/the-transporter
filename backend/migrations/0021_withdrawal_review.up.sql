-- A person checks every withdrawal before money leaves. Withdrawing moves a
-- transfer from 'ready' to 'requested'; an admin's approval queues it for the
-- bank. The sender only touches rows with approved_at set.
ALTER TABLE transfers DROP CONSTRAINT IF EXISTS transfers_status_check;
ALTER TABLE transfers ADD CONSTRAINT transfers_status_check
    CHECK (status IN ('ready', 'requested', 'queued', 'pending', 'sent', 'failed', 'needs_account'));
ALTER TABLE transfers
    ALTER COLUMN status SET DEFAULT 'ready',
    ADD COLUMN requested_at timestamptz,
    ADD COLUMN approved_at  timestamptz,
    ADD COLUMN approved_by  uuid REFERENCES users(id),
    ADD COLUMN review_note  text; -- why an admin sent it back to 'ready'
-- Nobody has looked at what was already queued, so it waits for a person too.
UPDATE transfers SET status = 'requested', requested_at = now(), attempts = 0 WHERE status IN ('queued', 'failed');
CREATE INDEX transfers_requested_idx ON transfers (requested_at) WHERE status = 'requested';

-- What was kept when a passenger cancelled a paid booking late.
ALTER TABLE bookings ADD COLUMN cancel_fee_kobo bigint NOT NULL DEFAULT 0 CHECK (cancel_fee_kobo >= 0);
