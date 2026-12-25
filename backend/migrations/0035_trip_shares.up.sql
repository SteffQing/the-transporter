-- "Share my trip": a passenger sends a link for one paid booking to someone
-- they trust, who can follow the car without signing in. The token is the
-- only key; it shows the trip only while the booking is paid and the trip
-- hasn't ended, and the passenger can stop it at any time.
CREATE TABLE trip_shares (
    token      text PRIMARY KEY,
    booking_id uuid NOT NULL REFERENCES bookings(id) ON DELETE CASCADE,
    created_at timestamptz NOT NULL DEFAULT now(),
    stopped_at timestamptz
);
-- One live link per booking: sharing again sends the same one.
CREATE UNIQUE INDEX trip_shares_live_idx ON trip_shares (booking_id) WHERE stopped_at IS NULL;
