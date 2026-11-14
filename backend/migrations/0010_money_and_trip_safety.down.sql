DROP INDEX IF EXISTS trips_in_progress_idx;
ALTER TABLE bookings DROP COLUMN IF EXISTS boarded_at, DROP COLUMN IF EXISTS board_attempts;
DROP INDEX IF EXISTS transfers_pending_idx;
CREATE INDEX transfers_pending_idx ON transfers (status) WHERE status IN ('queued', 'failed');
ALTER TABLE transfers DROP COLUMN IF EXISTS next_attempt_at;
ALTER TABLE payments DROP COLUMN IF EXISTS tsq_kobo;
