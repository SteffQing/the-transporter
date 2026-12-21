-- Go back to 4 seats per booking, but only while no booking is larger.
-- A larger booking is a real group that may have paid: shrinking or deleting
-- it would lose money, and adding the old check (even NOT VALID) would block
-- every later change to that row, refunds included. So if one exists the
-- wider check stays; the older backend still refuses new requests over 4.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM bookings WHERE seats > 4) THEN
        RAISE NOTICE 'bookings over 4 seats exist: keeping the 8-seat check';
    ELSE
        ALTER TABLE bookings DROP CONSTRAINT IF EXISTS bookings_seats_check;
        ALTER TABLE bookings ADD CONSTRAINT bookings_seats_check CHECK (seats BETWEEN 1 AND 4);
    END IF;
END $$;
