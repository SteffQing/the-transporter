-- Messages to our support team. A case is one conversation, about a trip or not.
CREATE TABLE support_cases (
    id          bigserial PRIMARY KEY,
    user_id     uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    booking_id  uuid REFERENCES bookings(id) ON DELETE SET NULL,
    trip_id     uuid REFERENCES trips(id) ON DELETE SET NULL,
    status      text NOT NULL DEFAULT 'open' CHECK (status IN ('open', 'closed')),
    created_at  timestamptz NOT NULL DEFAULT now(),
    updated_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX support_cases_user_idx ON support_cases (user_id, updated_at DESC);

CREATE TABLE support_messages (
    id          bigserial PRIMARY KEY,
    case_id     bigint NOT NULL REFERENCES support_cases(id) ON DELETE CASCADE,
    author_id   uuid REFERENCES users(id) ON DELETE SET NULL,
    from_us     boolean NOT NULL,
    body        text NOT NULL,
    created_at  timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX support_messages_case_idx ON support_messages (case_id, id);
