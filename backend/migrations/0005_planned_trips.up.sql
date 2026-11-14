-- Switch from on-demand dispatch to planned-trip sharing (the Project
-- Foundation model): drivers publish trips they're already making, with
-- ordered stops at approved points; passengers request seats on a segment,
-- the driver approves, the passenger pays within a window, the seat is confirmed.

ALTER TABLE ledger_entries DROP CONSTRAINT IF EXISTS ledger_entries_trip_id_fkey;
ALTER TABLE ledger_entries DROP COLUMN IF EXISTS trip_id;
DROP TABLE IF EXISTS trip_events;
DROP TABLE IF EXISTS trips;

CREATE TABLE trips (
    id                 uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    driver_id          uuid NOT NULL REFERENCES users(id),
    status             text NOT NULL DEFAULT 'published'
                       CHECK (status IN ('published', 'in_progress', 'completed', 'cancelled')),
    departure_at       timestamptz NOT NULL,
    seats_total        int NOT NULL CHECK (seats_total BETWEEN 1 AND 14),
    -- Driver-set contribution per seat for the whole route. Segments pay a share.
    contribution_kobo  bigint NOT NULL CHECK (contribution_kobo > 0),
    total_distance_m   int NOT NULL CHECK (total_distance_m > 0),
    notes              text NOT NULL DEFAULT '',
    cancel_reason      text,
    created_at         timestamptz NOT NULL DEFAULT now(),
    started_at         timestamptz,
    completed_at       timestamptz,
    cancelled_at       timestamptz
);
CREATE INDEX trips_departure_idx ON trips (departure_at) WHERE status = 'published';
CREATE INDEX trips_driver_idx ON trips (driver_id, departure_at DESC);

-- Ordered stops. Passengers can only board and alight at these, which is how
-- the no-detour rule is enforced: the driver never goes anywhere unplanned.
CREATE TABLE trip_stops (
    trip_id              uuid NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    seq                  int NOT NULL CHECK (seq >= 0),
    point_id             bigint NOT NULL REFERENCES pickup_points(id),
    minutes_after_start  int NOT NULL CHECK (minutes_after_start >= 0),
    distance_from_start_m int NOT NULL CHECK (distance_from_start_m >= 0),
    PRIMARY KEY (trip_id, seq),
    UNIQUE (trip_id, point_id)
);
CREATE INDEX trip_stops_point_idx ON trip_stops (point_id);

CREATE TABLE bookings (
    id             uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    trip_id        uuid NOT NULL REFERENCES trips(id),
    passenger_id   uuid NOT NULL REFERENCES users(id),
    board_seq      int NOT NULL,
    alight_seq     int NOT NULL,
    seats          int NOT NULL CHECK (seats BETWEEN 1 AND 4),
    amount_kobo    bigint NOT NULL CHECK (amount_kobo > 0),
    status         text NOT NULL DEFAULT 'pending' CHECK (status IN (
                       'pending',      -- waiting for the driver
                       'approved',     -- driver said yes; passenger must pay by pay_by (seat held)
                       'confirmed',    -- paid
                       'declined',     -- driver said no
                       'released',     -- not paid in time
                       'expired',      -- trip left before the driver answered
                       'cancelled',    -- by passenger or driver
                       'completed')),
    pay_by         timestamptz,
    boarding_code  text NOT NULL,
    cancelled_by   uuid REFERENCES users(id),
    cancel_reason  text,
    created_at     timestamptz NOT NULL DEFAULT now(),
    decided_at     timestamptz,
    paid_at        timestamptz,
    ended_at       timestamptz,
    CHECK (board_seq < alight_seq)
);
CREATE INDEX bookings_trip_idx ON bookings (trip_id);
CREATE INDEX bookings_passenger_idx ON bookings (passenger_id, created_at DESC);
CREATE INDEX bookings_pay_by_idx ON bookings (pay_by) WHERE status = 'approved';
-- One live booking per passenger per trip.
CREATE UNIQUE INDEX bookings_one_live ON bookings (trip_id, passenger_id)
    WHERE status IN ('pending', 'approved', 'confirmed');

ALTER TABLE ledger_entries ADD COLUMN booking_id uuid REFERENCES bookings(id);

-- Two-way ratings after a completed booking.
CREATE TABLE ratings (
    id          bigserial PRIMARY KEY,
    booking_id  uuid NOT NULL REFERENCES bookings(id),
    from_user   uuid NOT NULL REFERENCES users(id),
    to_user     uuid NOT NULL REFERENCES users(id),
    stars       int NOT NULL CHECK (stars BETWEEN 1 AND 5),
    comment     text NOT NULL DEFAULT '',
    created_at  timestamptz NOT NULL DEFAULT now(),
    UNIQUE (booking_id, from_user)
);
CREATE INDEX ratings_to_idx ON ratings (to_user);
