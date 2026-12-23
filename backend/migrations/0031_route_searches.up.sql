-- What people searched for, to show admins the busiest routes and the searches
-- that found no ride. Places and dates only: no user, seats, address or device.
-- searched_on is a day, not a moment, so a row can't be matched to a request
-- in any log. Coordinates are rounded to 2 decimals (about 1 km). Rows are
-- deleted after 90 days by the trip worker.
CREATE TABLE route_searches (
    id           bigserial PRIMARY KEY,
    from_name    text NOT NULL DEFAULT '',
    to_name      text NOT NULL DEFAULT '',
    from_lat     numeric(5, 2),
    from_lng     numeric(5, 2),
    to_lat       numeric(5, 2),
    to_lng       numeric(5, 2),
    travel_date  date NOT NULL,
    searched_on  date NOT NULL,
    results      int NOT NULL CHECK (results >= 0)
);
CREATE INDEX route_searches_day_idx ON route_searches (searched_on);
