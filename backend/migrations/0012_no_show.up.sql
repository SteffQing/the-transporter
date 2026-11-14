-- A passenger who paid but wasn't at the pickup stop. The driver marks it
-- (no_show_at) while waiting there; when the trip ends the booking becomes
-- 'no_show', part of the fare is refunded and the rest (no_show_fee_kobo)
-- is shared like a normal fare.
ALTER TABLE bookings
    ADD COLUMN no_show_at timestamptz,
    ADD COLUMN no_show_fee_kobo bigint NOT NULL DEFAULT 0 CHECK (no_show_fee_kobo >= 0);
ALTER TABLE bookings DROP CONSTRAINT IF EXISTS bookings_status_check;
ALTER TABLE bookings ADD CONSTRAINT bookings_status_check CHECK (status IN (
    'pending', 'approved', 'confirmed', 'declined', 'released', 'expired', 'cancelled', 'completed', 'no_show'));
