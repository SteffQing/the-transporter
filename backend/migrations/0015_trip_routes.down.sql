ALTER TABLE bookings DROP CONSTRAINT IF EXISTS bookings_board_before_alight;
ALTER TABLE bookings
    DROP COLUMN board_m, DROP COLUMN alight_m, DROP COLUMN board_name, DROP COLUMN alight_name,
    DROP COLUMN board_at, DROP COLUMN alight_at, DROP COLUMN board_lat, DROP COLUMN board_lng,
    DROP COLUMN alight_lat, DROP COLUMN alight_lng,
    ADD COLUMN board_seq int NOT NULL DEFAULT 0,
    ADD COLUMN alight_seq int NOT NULL DEFAULT 1,
    ADD CONSTRAINT bookings_board_seq_before_alight CHECK (board_seq < alight_seq);
ALTER TABLE trips DROP COLUMN route;
