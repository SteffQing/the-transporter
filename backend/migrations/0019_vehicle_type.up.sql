-- What kind of vehicle the driver registered: car, suv (covers minivans),
-- minibus or bus. The passenger-seat limit of each type lives in one Go map
-- (drivers.SeatLimit); the backfill below uses the same cut-offs: up to 4
-- seats is a car, up to 7 an suv, up to 18 a minibus, anything more a bus.
ALTER TABLE drivers ADD COLUMN vehicle_type text NOT NULL DEFAULT 'car'
    CHECK (vehicle_type IN ('car', 'suv', 'minibus', 'bus'));

UPDATE drivers SET vehicle_type = CASE
    WHEN seats <= 4 THEN 'car'
    WHEN seats <= 7 THEN 'suv'
    WHEN seats <= 18 THEN 'minibus'
    ELSE 'bus'
END;
