-- Payments: the bank's status check and its webhooks report the same money,
-- so they are kept apart and the larger of the two totals is what counts.
-- tsq_kobo is the latest total the status check reported; payment_receipts
-- holds webhook deposits only.
ALTER TABLE payments ADD COLUMN tsq_kobo bigint NOT NULL DEFAULT 0;
UPDATE payments p SET tsq_kobo = p.received_kobo
    WHERE EXISTS (SELECT 1 FROM payment_receipts r WHERE r.payment_id = p.id AND r.txn_id LIKE 'tsq:%');
DELETE FROM payment_receipts WHERE txn_id LIKE 'tsq:%';

-- Transfers: a failed transfer waits before its next try instead of using
-- every attempt within seconds.
ALTER TABLE transfers ADD COLUMN next_attempt_at timestamptz NOT NULL DEFAULT now();
DROP INDEX IF EXISTS transfers_pending_idx;
CREATE INDEX transfers_pending_idx ON transfers (next_attempt_at) WHERE status IN ('queued', 'failed');

-- Boarding: the driver enters the passenger's code at pickup. Only boarded
-- passengers pay the driver; the rest are refunded when the trip ends.
ALTER TABLE bookings
    ADD COLUMN boarded_at timestamptz,
    ADD COLUMN board_attempts int NOT NULL DEFAULT 0;

-- For the worker that ends trips nobody started or completed.
CREATE INDEX trips_in_progress_idx ON trips (departure_at) WHERE status = 'in_progress';
