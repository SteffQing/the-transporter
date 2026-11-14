UPDATE bookings SET status = 'cancelled' WHERE status = 'no_show';
ALTER TABLE bookings DROP CONSTRAINT IF EXISTS bookings_status_check;
ALTER TABLE bookings ADD CONSTRAINT bookings_status_check CHECK (status IN (
    'pending', 'approved', 'confirmed', 'declined', 'released', 'expired', 'cancelled', 'completed'));
ALTER TABLE bookings DROP COLUMN IF EXISTS no_show_at, DROP COLUMN IF EXISTS no_show_fee_kobo;
