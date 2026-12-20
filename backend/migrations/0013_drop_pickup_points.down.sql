-- Recreates the pickup-point tables emptied; seeded points and distances are
-- not restored. Stops only link back to a point whose name, city and
-- location match one, so existing stops keep their details in place.

CREATE TABLE pickup_points (
    id         bigserial PRIMARY KEY,
    name       text NOT NULL,
    area       text NOT NULL DEFAULT '',
    city       text NOT NULL,
    location   geography(Point, 4326) NOT NULL,
    active     boolean NOT NULL DEFAULT true,
    created_at timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX pickup_points_location_idx ON pickup_points USING gist (location);

CREATE TABLE point_distances (
    from_point_id  bigint NOT NULL REFERENCES pickup_points(id) ON DELETE CASCADE,
    to_point_id    bigint NOT NULL REFERENCES pickup_points(id) ON DELETE CASCADE,
    distance_m     int NOT NULL CHECK (distance_m > 0),
    duration_s     int NOT NULL CHECK (duration_s > 0),
    updated_at     timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (from_point_id, to_point_id)
);

DROP INDEX trip_stops_city_idx;

ALTER TABLE trip_stops ADD COLUMN point_id bigint REFERENCES pickup_points(id);

UPDATE trip_stops s
SET point_id = p.id
FROM pickup_points p
WHERE p.name = s.name AND p.city = s.city AND ST_DWithin(p.location, s.location, 1);

DELETE FROM trip_stops WHERE point_id IS NULL;

ALTER TABLE trip_stops
    ALTER COLUMN point_id SET NOT NULL,
    ADD CONSTRAINT trip_stops_trip_id_point_id_key UNIQUE (trip_id, point_id),
    DROP COLUMN name,
    DROP COLUMN area,
    DROP COLUMN city,
    DROP COLUMN location;

CREATE INDEX trip_stops_point_idx ON trip_stops (point_id);
