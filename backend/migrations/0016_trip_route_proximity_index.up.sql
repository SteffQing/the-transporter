-- Speed up route-proximity discovery for the passenger home feed.
-- The query uses ST_DWithin(route::geography, point::geography, radius_m).
CREATE INDEX trips_route_geog_gist_idx
    ON trips USING GIST ((route::geography))
    WHERE status = 'published' AND route IS NOT NULL;
