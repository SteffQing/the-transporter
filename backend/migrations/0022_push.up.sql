-- Phones that get push notifications. A token belongs to one person: if
-- someone else signs in on the same phone, it moves to them.
CREATE TABLE device_tokens (
    token       text PRIMARY KEY,
    user_id     uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    platform    text NOT NULL DEFAULT 'android' CHECK (platform IN ('android')),
    updated_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX device_tokens_user_idx ON device_tokens (user_id);

-- Set when the "about 10 minutes left to pay" reminder went out, so a restart can't send it twice.
ALTER TABLE bookings ADD COLUMN pay_soon_at timestamptz;
