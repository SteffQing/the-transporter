-- Vehicle papers belong to the vehicle. When a driver deletes their vehicle,
-- its checks become 'withdrawn': the history still shows what was approved,
-- and the new vehicle needs its own papers.
ALTER TABLE checks DROP CONSTRAINT IF EXISTS checks_status_check;
ALTER TABLE checks ADD CONSTRAINT checks_status_check CHECK (status IN ('started', 'abandoned', 'submitted', 'approved', 'rejected', 'withdrawn'));
