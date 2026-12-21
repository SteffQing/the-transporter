-- Account numbers are kept as they are: people here share them freely to get
-- paid. Rows saved before this are unlocked when the server starts, because
-- only it has the key.
ALTER TABLE bank_accounts ADD COLUMN account_number text, ALTER COLUMN account_enc DROP NOT NULL;
