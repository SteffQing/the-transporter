UPDATE checks SET status = 'rejected' WHERE status = 'withdrawn';
ALTER TABLE checks DROP CONSTRAINT IF EXISTS checks_status_check;
ALTER TABLE checks ADD CONSTRAINT checks_status_check CHECK (status IN ('started', 'abandoned', 'submitted', 'approved', 'rejected'));
