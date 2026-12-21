-- Go back to 8 seats per booking, but only while no booking is larger.
-- A larger booking is a real group that may have paid: shrinking or deleting
-- it would lose money, and adding the old check (even NOT VALID) would block
-- every later change to that row, refunds included. So if one exists the
-- open check stays; the older backend still refuses new requests over 8.
DO $$
BEGIN
    IF EXISTS (SELECT 1 FROM bookings WHERE seats > 8) THEN
        RAISE NOTICE 'bookings over 8 seats exist: keeping the open seats check';
    ELSE
        ALTER TABLE bookings DROP CONSTRAINT IF EXISTS bookings_seats_check;
        ALTER TABLE bookings ADD CONSTRAINT bookings_seats_check CHECK (seats BETWEEN 1 AND 8);
    END IF;
END $$;
