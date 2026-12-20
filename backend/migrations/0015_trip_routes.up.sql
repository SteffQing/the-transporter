-- A trip now stores the driving route between its origin and destination, and
-- riders book seats by distance along that route rather than by stop number:
-- they board and get off anywhere along the driver's road. The route is
-- planned when the driver publishes; older trips get theirs the first time
-- they are searched.

ALTER TABLE trips ADD COLUMN route geometry(LineString, 4326);

ALTER TABLE bookings DROP COLUMN board_seq, DROP COLUMN alight_seq;

-- Positions are metres from the start of the trip's route (0 = origin).
-- Names, times and coordinates are snapshotted from the trip's route when the
-- request is made, so views, the payment deadline and no-show checks don't
-- need to re-derive them.
ALTER TABLE bookings
    ADD COLUMN board_m     int         NOT NULL CHECK (board_m >= 0),
    ADD COLUMN alight_m    int         NOT NULL CHECK (alight_m > 0),
    ADD COLUMN board_name  text        NOT NULL DEFAULT '',
    ADD COLUMN alight_name text        NOT NULL DEFAULT '',
    ADD COLUMN board_at    timestamptz NOT NULL,
    ADD COLUMN alight_at   timestamptz NOT NULL,
    ADD COLUMN board_lat   float8      NOT NULL,
    ADD COLUMN board_lng   float8      NOT NULL,
    ADD COLUMN alight_lat  float8      NOT NULL,
    ADD COLUMN alight_lng  float8      NOT NULL,
    ADD CONSTRAINT bookings_board_before_alight CHECK (board_m < alight_m);
