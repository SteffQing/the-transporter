-- Every trip says how booking requests are handled: 'manual' (the driver
-- approves each request) or 'auto' (the request is approved straight away and
-- the passenger can pay right away). Existing trips keep manual approval.
ALTER TABLE trips
    ADD COLUMN approval text NOT NULL DEFAULT 'manual' CHECK (approval IN ('auto', 'manual'));
