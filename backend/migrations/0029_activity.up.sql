-- What admins did, to whom, when and why. Each row is written in the same
-- transaction as the thing it describes. The database itself refuses to change
-- or remove one, so not even a bug in the API can.
CREATE TABLE activity (
    id           bigserial PRIMARY KEY,
    at           timestamptz NOT NULL DEFAULT now(),
    admin_id     uuid NOT NULL REFERENCES users(id),
    action       text NOT NULL,
    person_id    uuid REFERENCES users(id), -- who it was done to; empty for a money download
    about        uuid[] NOT NULL DEFAULT '{}', -- everyone it concerns: it is listed on their pages
    trip_id      uuid REFERENCES trips(id),
    booking_id   uuid REFERENCES bookings(id),
    amount_kobo  bigint,
    detail       text NOT NULL DEFAULT '', -- the kind of check, the role, the dates
    reason       text NOT NULL DEFAULT ''
);
CREATE INDEX activity_about_idx ON activity USING gin (about);

CREATE FUNCTION activity_is_final() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'the activity log can''t be changed';
END $$;
CREATE TRIGGER activity_no_change BEFORE UPDATE OR DELETE ON activity
    FOR EACH ROW EXECUTE FUNCTION activity_is_final();
CREATE TRIGGER activity_no_truncate BEFORE TRUNCATE ON activity
    FOR EACH STATEMENT EXECUTE FUNCTION activity_is_final();

-- "Load more" walks these lists by date.
CREATE INDEX trips_list_idx ON trips (departure_at DESC, id DESC);
CREATE INDEX users_list_idx ON users (created_at DESC, id DESC);
