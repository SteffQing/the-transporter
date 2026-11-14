CREATE EXTENSION IF NOT EXISTS postgis;
CREATE EXTENSION IF NOT EXISTS citext;

-- ---------- identity ----------
CREATE TABLE users (
    id          uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    email       citext NOT NULL UNIQUE,
    phone       text UNIQUE,
    full_name   text NOT NULL DEFAULT '',
    role        text NOT NULL DEFAULT 'rider' CHECK (role IN ('rider', 'driver', 'admin')),
    created_at  timestamptz NOT NULL DEFAULT now()
);

CREATE TABLE otp_codes (
    id           bigserial PRIMARY KEY,
    email        citext NOT NULL,
    code_hash    bytea NOT NULL,
    attempts     int NOT NULL DEFAULT 0,
    expires_at   timestamptz NOT NULL,
    consumed_at  timestamptz,
    created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX otp_codes_email_idx ON otp_codes (email, created_at DESC);

CREATE TABLE refresh_tokens (
    id          bigserial PRIMARY KEY,
    user_id     uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    token_hash  bytea NOT NULL UNIQUE,
    expires_at  timestamptz NOT NULL,
    revoked_at  timestamptz,
    created_at  timestamptz NOT NULL DEFAULT now()
);

-- Passkeys (WebAuthn). Filled in once the passkey flow lands.
CREATE TABLE passkeys (
    id             bigserial PRIMARY KEY,
    user_id        uuid NOT NULL REFERENCES users(id) ON DELETE CASCADE,
    credential_id  bytea NOT NULL UNIQUE,
    public_key     bytea NOT NULL,
    sign_count     bigint NOT NULL DEFAULT 0,
    transports     text[] NOT NULL DEFAULT '{}',
    created_at     timestamptz NOT NULL DEFAULT now(),
    last_used_at   timestamptz
);

-- ---------- drivers ----------
CREATE TABLE drivers (
    user_id        uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    status         text NOT NULL DEFAULT 'pending' CHECK (status IN ('pending', 'approved', 'suspended')),
    vehicle_make   text NOT NULL DEFAULT '',
    vehicle_model  text NOT NULL DEFAULT '',
    vehicle_color  text NOT NULL DEFAULT '',
    plate_number   text NOT NULL DEFAULT '',
    seats          int NOT NULL DEFAULT 4 CHECK (seats > 0),
    created_at     timestamptz NOT NULL DEFAULT now()
);

-- ---------- places ----------
-- Pickup/drop-off is restricted to curated busy places.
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

-- ---------- trips ----------
CREATE TABLE trips (
    id                uuid PRIMARY KEY DEFAULT gen_random_uuid(),
    rider_id          uuid NOT NULL REFERENCES users(id),
    driver_id         uuid REFERENCES users(id),
    pickup_point_id   bigint NOT NULL REFERENCES pickup_points(id),
    dropoff_point_id  bigint NOT NULL REFERENCES pickup_points(id),
    seats             int NOT NULL DEFAULT 1 CHECK (seats > 0),
    status            text NOT NULL,
    fare_kobo         bigint NOT NULL CHECK (fare_kobo >= 0),
    payment_method    text NOT NULL CHECK (payment_method IN ('wallet', 'cash')),
    cancel_reason     text,
    cancelled_by      uuid REFERENCES users(id),
    requested_at      timestamptz NOT NULL DEFAULT now(),
    matched_at        timestamptz,
    arrived_at        timestamptz,
    started_at        timestamptz,
    completed_at      timestamptz,
    cancelled_at      timestamptz,
    CHECK (pickup_point_id <> dropoff_point_id)
);
CREATE INDEX trips_rider_idx ON trips (rider_id, requested_at DESC);
CREATE INDEX trips_driver_idx ON trips (driver_id, requested_at DESC);
-- A rider can only have one open trip at a time.
CREATE UNIQUE INDEX trips_one_open_per_rider ON trips (rider_id)
    WHERE status IN ('requested', 'matched', 'driver_arrived', 'in_progress');

CREATE TABLE trip_events (
    id           bigserial PRIMARY KEY,
    trip_id      uuid NOT NULL REFERENCES trips(id) ON DELETE CASCADE,
    from_status  text NOT NULL,
    to_status    text NOT NULL,
    actor_id     uuid REFERENCES users(id),
    created_at   timestamptz NOT NULL DEFAULT now()
);

-- ---------- money (all amounts in kobo) ----------
CREATE TABLE wallets (
    user_id       uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    balance_kobo  bigint NOT NULL DEFAULT 0 CHECK (balance_kobo >= 0),
    updated_at    timestamptz NOT NULL DEFAULT now()
);

-- Append-only. Every balance change has exactly one entry; reference makes
-- webhook processing idempotent.
CREATE TABLE ledger_entries (
    id           bigserial PRIMARY KEY,
    user_id      uuid NOT NULL REFERENCES users(id),
    trip_id      uuid REFERENCES trips(id),
    kind         text NOT NULL CHECK (kind IN ('topup', 'ride_charge', 'driver_earning', 'payout', 'refund')),
    amount_kobo  bigint NOT NULL,
    reference    text NOT NULL UNIQUE,
    created_at   timestamptz NOT NULL DEFAULT now()
);
CREATE INDEX ledger_entries_user_idx ON ledger_entries (user_id, created_at DESC);

-- Each rider gets a dedicated account number for wallet top-ups by transfer.
CREATE TABLE virtual_accounts (
    user_id         uuid PRIMARY KEY REFERENCES users(id) ON DELETE CASCADE,
    provider        text NOT NULL,
    account_number  text NOT NULL UNIQUE,
    account_name    text NOT NULL,
    bank_name       text NOT NULL,
    provider_ref    text NOT NULL,
    created_at      timestamptz NOT NULL DEFAULT now()
);
