-- Accounts saved as plain text can't be sealed from SQL, so they have to be added again.
DELETE FROM bank_accounts WHERE account_enc IS NULL;
ALTER TABLE bank_accounts DROP COLUMN account_number, ALTER COLUMN account_enc SET NOT NULL;
