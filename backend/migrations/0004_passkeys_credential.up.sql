-- Store the full WebAuthn credential as JSON (public key, flags, AAGUID,
-- sign count) so the library gets back exactly what it produced.
ALTER TABLE passkeys
    ALTER COLUMN public_key DROP NOT NULL,
    ADD COLUMN credential jsonb NOT NULL DEFAULT '{}',
    ADD COLUMN name text NOT NULL DEFAULT '';
