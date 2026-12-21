-- A booking can hold as many seats as the trip has. The limit used to be 8
-- here and in code; now it is the trip's own seats_total (which comes from
-- the driver's registered vehicle), checked by the service. The database only
-- keeps the floor so a booking can never hold zero or negative seats.
ALTER TABLE bookings DROP CONSTRAINT IF EXISTS bookings_seats_check;
ALTER TABLE bookings ADD CONSTRAINT bookings_seats_check CHECK (seats >= 1);
