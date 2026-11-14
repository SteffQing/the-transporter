-- Identity and vehicle checks, reviewed by hand in the admin dashboard.
-- Uploaded images are deleted once a check is decided (see verification
-- package); only the outcome is kept.
CREATE TABLE checks (
    id           bigserial PRIMARY KEY,
    user_id      uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    kind         text NOT NULL CHECK (kind IN ('nin', 'licence', 'vehicle')),
    status       text NOT NULL DEFAULT 'submitted' CHECK (status IN ('submitted', 'approved', 'rejected')),
    details      jsonb NOT NULL DEFAULT '{}',  -- e.g. licence number, plate, insurance policy
    files        text[] NOT NULL DEFAULT '{}', -- stored file names; emptied after review
    note         text NOT NULL DEFAULT '',     -- reason shown to the user on rejection
    reviewed_by  uuid REFERENCES users(id),
    submitted_at timestamptz NOT NULL DEFAULT now(),
    reviewed_at  timestamptz
);
CREATE INDEX checks_queue_idx ON checks (submitted_at) WHERE status = 'submitted';
CREATE INDEX checks_user_idx ON checks (user_id, kind, submitted_at DESC);

ALTER TABLE users ADD COLUMN id_verified_at timestamptz;
ALTER TABLE drivers
    ADD COLUMN licence_verified_at timestamptz,
    ADD COLUMN vehicle_verified_at timestamptz;

-- What each person agreed to, and when. NDPA puts the burden of proving
-- consent on us, so every acceptance and withdrawal is recorded.
CREATE TABLE consents (
    id            bigserial PRIMARY KEY,
    user_id       uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    document      text NOT NULL CHECK (document IN ('privacy_notice', 'identity_check')),
    version       text NOT NULL,
    accepted_at   timestamptz NOT NULL DEFAULT now(),
    withdrawn_at  timestamptz,
    ip            text NOT NULL DEFAULT '',
    user_agent    text NOT NULL DEFAULT ''
);
CREATE INDEX consents_user_idx ON consents (user_id, document, accepted_at DESC);
