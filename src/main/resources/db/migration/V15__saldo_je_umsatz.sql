-- Saldo je Umsatz: Kontostand nach der Buchung laut Bank (MT940/CAMT, PSD2, CSV-Spalte „Saldo“); NULL = nicht
-- geliefert. Nicht Teil des Fingerprints.
ALTER TABLE booking_entry ADD COLUMN balance_after DECIMAL(19, 2);

-- Saldo-Historie: je Konto und Tag der zuletzt bekannte Kontostand (Saldoabruf oder Tagesendstand aus den Umsätzen).
CREATE SEQUENCE account_balance_seq START WITH 1 INCREMENT BY 50;
CREATE TABLE account_balance (
    id           BIGINT         NOT NULL PRIMARY KEY,
    account_id   BIGINT         NOT NULL,
    balance_date DATE           NOT NULL,
    amount       DECIMAL(19, 2) NOT NULL,
    currency     VARCHAR(3),
    fetched_at   TIMESTAMP      NOT NULL,
    CONSTRAINT fk_account_balance_account FOREIGN KEY (account_id) REFERENCES account (id) ON DELETE CASCADE,
    CONSTRAINT uq_account_balance_day UNIQUE (account_id, balance_date)
);
