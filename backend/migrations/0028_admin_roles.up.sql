-- Two kinds of admin. Everyone who is an admin today becomes a super admin, so
-- the owner isn't locked out.
ALTER TABLE users DROP CONSTRAINT IF EXISTS users_role_check;
ALTER TABLE users ADD CONSTRAINT users_role_check CHECK (role IN ('rider', 'driver', 'admin', 'super_admin'));
UPDATE users SET role = 'super_admin' WHERE role = 'admin';

-- Who was blocked or suspended, by whom and why. Kept after it is lifted.
CREATE TABLE restrictions (
    id          bigserial PRIMARY KEY,
    user_id     uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    kind        text NOT NULL CHECK (kind IN ('block', 'suspension')),
    reason      text NOT NULL,
    made_by     uuid REFERENCES users(id),
    created_at  timestamptz NOT NULL DEFAULT now(),
    lifted_by   uuid REFERENCES users(id),
    lifted_at   timestamptz
);
CREATE UNIQUE INDEX restrictions_active_idx ON restrictions (user_id, kind) WHERE lifted_at IS NULL;
CREATE INDEX restrictions_user_idx ON restrictions (user_id, created_at DESC);

-- Browsers of admins who turned alerts on.
ALTER TABLE device_tokens DROP CONSTRAINT IF EXISTS device_tokens_platform_check;
ALTER TABLE device_tokens ADD CONSTRAINT device_tokens_platform_check CHECK (platform IN ('android', 'web'));

-- One row per round of alert emails: the limits hold across restarts.
CREATE TABLE alert_emails (
    id          bigserial PRIMARY KEY,
    sent_at     timestamptz NOT NULL DEFAULT now(),
    recipients  int NOT NULL
);
-- Set once an email has said this one is waiting.
ALTER TABLE checks ADD COLUMN alerted_at timestamptz;
ALTER TABLE transfers ADD COLUMN alerted_at timestamptz;
