-- A sign-in email change waiting for its code. The code goes to the NEW address
-- and only the hash is kept. One row per person: asking again replaces it.
-- The row is deleted when the change is confirmed or the account is closed.
CREATE TABLE email_changes (
    user_id     uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    new_email   citext NOT NULL,
    code_hash   bytea NOT NULL,
    attempts    int NOT NULL DEFAULT 0,
    expires_at  timestamptz NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now()
);
