-- A driver can have more than one vehicle. The list lives here. The vehicle
-- columns on drivers stay as a copy of the first one (the oldest), because
-- trips, search and the admin site already read them from there.
CREATE TABLE vehicles (
    id            uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    driver_id     uuid NOT NULL REFERENCES drivers(user_id) ON DELETE CASCADE,
    vehicle_make  text NOT NULL,
    vehicle_model text NOT NULL,
    vehicle_color text NOT NULL DEFAULT '',
    plate_number  text NOT NULL,
    seats         int NOT NULL CHECK (seats > 0),
    vehicle_type  text NOT NULL CHECK (vehicle_type IN ('car', 'suv', 'minibus', 'bus')),
    created_at    timestamptz NOT NULL DEFAULT now()
);

CREATE UNIQUE INDEX vehicles_driver_plate_idx ON vehicles (driver_id, plate_number);
CREATE INDEX vehicles_driver_idx ON vehicles (driver_id, created_at);

INSERT INTO vehicles (driver_id, vehicle_make, vehicle_model, vehicle_color, plate_number, seats, vehicle_type, created_at)
SELECT user_id, vehicle_make, vehicle_model, vehicle_color, plate_number, seats, vehicle_type, created_at
FROM drivers WHERE plate_number <> '' AND vehicle_make <> '';
