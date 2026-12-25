-- Whether withdrawals are approved by a person or by the server. One row; the
-- activity log keeps who changed it and when.
CREATE TABLE payout_settings (
    only_row     boolean PRIMARY KEY DEFAULT true CHECK (only_row),
    auto_approve boolean NOT NULL DEFAULT false,
    changed_by   uuid REFERENCES users(id),
    changed_at   timestamptz
);
INSERT INTO payout_settings DEFAULT VALUES;

ALTER TABLE transfers
    -- An admin has sent this back before, so the server never approves it alone.
    ADD COLUMN sent_back  boolean NOT NULL DEFAULT false,
    -- Since when the bank owes us a final answer.
    ADD COLUMN pending_at timestamptz,
    -- How many times the bank finally refused it. Each new try after a refusal
    -- needs a new reference: the bank turns away one it has seen.
    ADD COLUMN refusals   int NOT NULL DEFAULT 0;
UPDATE transfers SET pending_at = now() WHERE status = 'pending';
