-- Konten gehören zu einem Bank-Zugang, Umsätze bekommen Valuta und Duplikaterkennung,
-- Überweisungen werden protokolliert.

-- Die PIN wird nie gespeichert; die Spalte fällt weg. Die HBCI-Version wurde nie genutzt.
ALTER TABLE bank_access DROP COLUMN pin;
ALTER TABLE bank_access DROP COLUMN hbci_version;
ALTER TABLE bank_access ALTER COLUMN name SET NOT NULL;
ALTER TABLE bank_access ALTER COLUMN bank_code SET NOT NULL;
ALTER TABLE bank_access ALTER COLUMN user_id SET NOT NULL;
ALTER TABLE bank_access ALTER COLUMN fints_url SET NOT NULL;

-- Bisherige Konten und Umsätze hatten keinen Bezug zu einem Zugang und lassen sich nicht zuordnen.
-- Sie werden beim nächsten Abruf neu angelegt.
DELETE FROM booking_entry;
DELETE FROM account;

ALTER TABLE account ADD COLUMN bank_access_id BIGINT NOT NULL;
ALTER TABLE account ADD COLUMN account_type VARCHAR(255);
ALTER TABLE account ADD COLUMN currency VARCHAR(3);
ALTER TABLE account ADD COLUMN owner_name VARCHAR(255);
ALTER TABLE account ADD COLUMN balance NUMERIC(38, 2);
ALTER TABLE account ADD COLUMN balance_timestamp TIMESTAMP(6);
ALTER TABLE account ADD COLUMN bookings_fetched_at TIMESTAMP(6);
ALTER TABLE account ALTER COLUMN iban SET NOT NULL;
ALTER TABLE account ADD CONSTRAINT fk_account_bank_access
    FOREIGN KEY (bank_access_id) REFERENCES bank_access (id) ON DELETE CASCADE;
ALTER TABLE account ADD CONSTRAINT uk_account_access_iban UNIQUE (bank_access_id, iban);

ALTER TABLE booking_entry DROP CONSTRAINT FKAL6JD438APRA9I572LYOU1VC5;
ALTER TABLE booking_entry ADD CONSTRAINT fk_booking_account
    FOREIGN KEY (account_id) REFERENCES account (id) ON DELETE CASCADE;
ALTER TABLE booking_entry ADD COLUMN value_date DATE;
ALTER TABLE booking_entry ADD COLUMN counterparty_iban VARCHAR(34);
ALTER TABLE booking_entry ADD COLUMN category VARCHAR(255);
ALTER TABLE booking_entry ADD COLUMN bank_reference VARCHAR(255);
ALTER TABLE booking_entry ADD COLUMN fingerprint VARCHAR(64) NOT NULL;
ALTER TABLE booking_entry ALTER COLUMN purpose SET DATA TYPE VARCHAR(2000);
ALTER TABLE booking_entry ALTER COLUMN currency SET DATA TYPE VARCHAR(3);
ALTER TABLE booking_entry ALTER COLUMN booking_date SET NOT NULL;
ALTER TABLE booking_entry ALTER COLUMN amount SET NOT NULL;
ALTER TABLE booking_entry ADD CONSTRAINT uk_booking_account_fingerprint UNIQUE (account_id, fingerprint);
CREATE INDEX ix_booking_account_date ON booking_entry (account_id, booking_date);

CREATE SEQUENCE transfer_seq START WITH 1 INCREMENT BY 50;
CREATE TABLE transfer (
    id             BIGINT NOT NULL PRIMARY KEY,
    account_id     BIGINT NOT NULL,
    recipient_name VARCHAR(70) NOT NULL,
    recipient_iban VARCHAR(34) NOT NULL,
    recipient_bic  VARCHAR(11),
    amount         NUMERIC(38, 2) NOT NULL,
    currency       VARCHAR(3) NOT NULL,
    purpose        VARCHAR(140),
    execution_date DATE,
    status         VARCHAR(20) NOT NULL,
    created_at     TIMESTAMP(6) NOT NULL,
    executed_at    TIMESTAMP(6),
    bank_message   VARCHAR(2000),
    CONSTRAINT fk_transfer_account FOREIGN KEY (account_id) REFERENCES account (id) ON DELETE CASCADE
);
