DROP TABLE IF EXISTS webhook_events;
ALTER TABLE checks DROP COLUMN IF EXISTS provider;
ALTER TABLE checks DROP CONSTRAINT IF EXISTS checks_status_check;
ALTER TABLE checks ADD CONSTRAINT checks_status_check CHECK (status IN ('submitted', 'approved', 'rejected'));
