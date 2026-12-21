-- One booking can now hold up to 8 seats (was 4), so a family or a group
-- travelling by minibus books once. The limit in code is trip.MaxBookingSeats.
ALTER TABLE bookings DROP CONSTRAINT IF EXISTS bookings_seats_check;
ALTER TABLE bookings ADD CONSTRAINT bookings_seats_check CHECK (seats BETWEEN 1 AND 8);
