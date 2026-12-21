-- The type is always derivable from seats, so dropping it loses nothing.
ALTER TABLE drivers DROP COLUMN IF EXISTS vehicle_type;
