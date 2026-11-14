-- Hosted identity checks (Ninja): a check is "started" when the link is
-- created and decided when the provider's webhook arrives. Starting again
-- marks the previous unfinished link "abandoned".
ALTER TABLE checks DROP CONSTRAINT IF EXISTS checks_status_check;
ALTER TABLE checks ADD CONSTRAINT checks_status_check
    CHECK (status IN ('started', 'abandoned', 'submitted', 'approved', 'rejected'));
ALTER TABLE checks ADD COLUMN provider text NOT NULL DEFAULT 'manual';

-- Webhook deliveries already handled (providers retry; this makes them no-ops).
CREATE TABLE webhook_events (
    provider     text NOT NULL,
    event_id     text NOT NULL,
    received_at  timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (provider, event_id)
);
