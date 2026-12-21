-- photo names a file in the photos store. deleted_at: the person closed their
-- account; the row stays, emptied, because trips and payments point at it.
ALTER TABLE users ADD COLUMN photo text, ADD COLUMN deleted_at timestamptz;
