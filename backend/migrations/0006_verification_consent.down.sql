DROP TABLE IF EXISTS consents;
ALTER TABLE drivers DROP COLUMN IF EXISTS vehicle_verified_at, DROP COLUMN IF EXISTS licence_verified_at;
ALTER TABLE users DROP COLUMN IF EXISTS id_verified_at;
DROP TABLE IF EXISTS checks;
