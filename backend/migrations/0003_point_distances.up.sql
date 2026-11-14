-- Road distance/duration between curated points, computed offline once
-- (OSRM on a dev machine) and loaded through the admin API. This replaces a
-- live routing server, which would not fit on a small VPS.
CREATE TABLE point_distances (
    from_point_id  bigint NOT NULL REFERENCES pickup_points(id) ON DELETE CASCADE,
    to_point_id    bigint NOT NULL REFERENCES pickup_points(id) ON DELETE CASCADE,
    distance_m     int NOT NULL CHECK (distance_m > 0),
    duration_s     int NOT NULL CHECK (duration_s > 0),
    updated_at     timestamptz NOT NULL DEFAULT now(),
    PRIMARY KEY (from_point_id, to_point_id)
);
