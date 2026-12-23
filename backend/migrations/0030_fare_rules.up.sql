-- Commission and refund rules, kept as versions. A row is never changed or
-- removed: saving new rules adds a row, and every booking keeps the version
-- that was current when it was made, so a change only reaches new bookings.
-- The first row is written by the API at start-up from the old .env values.
CREATE TABLE fare_rules (
    id                bigserial PRIMARY KEY,
    commission_pct    integer NOT NULL CHECK (commission_pct BETWEEN 0 AND 50),
    no_show_refund_pct integer NOT NULL CHECK (no_show_refund_pct BETWEEN 0 AND 100),
    -- [{"within_minutes": 1440, "refund_pct": 75}, ...], shortest notice first
    late_cancel       jsonb NOT NULL DEFAULT '[]',
    created_by        uuid REFERENCES users(id), -- empty for the first, seeded one
    created_at        timestamptz NOT NULL DEFAULT now()
);

CREATE FUNCTION fare_rules_are_final() RETURNS trigger LANGUAGE plpgsql AS $$
BEGIN
    RAISE EXCEPTION 'fare rules can''t be changed, save a new version instead';
END $$;
CREATE TRIGGER fare_rules_no_change BEFORE UPDATE OR DELETE ON fare_rules
    FOR EACH ROW EXECUTE FUNCTION fare_rules_are_final();
CREATE TRIGGER fare_rules_no_truncate BEFORE TRUNCATE ON fare_rules
    FOR EACH STATEMENT EXECUTE FUNCTION fare_rules_are_final();

-- Empty for bookings made before this: the API stamps them with the first rule.
ALTER TABLE bookings ADD COLUMN rules_id bigint REFERENCES fare_rules(id);
