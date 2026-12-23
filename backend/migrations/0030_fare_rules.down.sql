ALTER TABLE bookings DROP COLUMN IF EXISTS rules_id;
DROP TABLE IF EXISTS fare_rules;
DROP FUNCTION IF EXISTS fare_rules_are_final();
