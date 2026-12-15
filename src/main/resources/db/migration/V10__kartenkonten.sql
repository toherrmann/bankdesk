-- Konten ohne IBAN (Kreditkarten): erkannt über die Kontonummer der Bank (bei Kreditkarten die Kartennummer).
ALTER TABLE account ALTER COLUMN iban DROP NOT NULL;
ALTER TABLE account ADD COLUMN account_number VARCHAR(34);
ALTER TABLE account ADD CONSTRAINT uk_account_access_number UNIQUE (bank_access_id, account_number);
ALTER TABLE account ADD CONSTRAINT ck_account_iban_or_number CHECK (iban IS NOT NULL OR account_number IS NOT NULL);
