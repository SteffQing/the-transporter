-- Pickup points are gone. A trip stop now carries its own name, area, city
-- and location instead of pointing at a curated pickup_points row; search
-- matches on the stop's city. point_distances goes with it: stop distances
-- are estimated from straight-line distance for now, and real road distances
-- will come from the routing service later.

ALTER TABLE trip_stops
    ADD COLUMN name     text NOT NULL DEFAULT '',
    ADD COLUMN area     text NOT NULL DEFAULT '',
    ADD COLUMN city     text NOT NULL DEFAULT '',
    ADD COLUMN location geography(Point, 4326);

-- Keep any existing stops: copy their pickup point's details across.
UPDATE trip_stops s
SET name = p.name, area = p.area, city = p.city, location = p.location
FROM pickup_points p
WHERE p.id = s.point_id;

-- A stop whose pickup point no longer existed can't be shown or matched; drop it.
DELETE FROM trip_stops WHERE location IS NULL;

ALTER TABLE trip_stops
    ALTER COLUMN location SET NOT NULL,
    DROP COLUMN point_id;

CREATE INDEX trip_stops_city_idx ON trip_stops (city);

DROP TABLE point_distances;
DROP TABLE pickup_points;
