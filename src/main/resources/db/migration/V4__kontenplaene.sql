-- Kontenpläne (z. B. SKR03, SKR04, eigene Pläne) mit ihren Sachkonten und Zuordnung eines Sachkontos je Umsatz.
-- Jedes Bankkonto kann einen Kontenplan haben, aus dem die Bezeichnungen seiner Umsätze kommen.
CREATE SEQUENCE chart_of_accounts_seq START WITH 1 INCREMENT BY 50;
CREATE TABLE chart_of_accounts (
    id   BIGINT NOT NULL PRIMARY KEY,
    name VARCHAR(255) NOT NULL,
    CONSTRAINT uk_chart_of_accounts_name UNIQUE (name)
);

-- Sachkonten: Nummer je Kontenplan eindeutig; Löschen des Plans entfernt seine Sachkonten.
CREATE SEQUENCE ledger_account_seq START WITH 1 INCREMENT BY 50;
CREATE TABLE ledger_account (
    id                   BIGINT NOT NULL PRIMARY KEY,
    chart_of_accounts_id BIGINT NOT NULL,
    number               VARCHAR(10) NOT NULL,
    name                 VARCHAR(255) NOT NULL,
    CONSTRAINT fk_ledger_account_chart
        FOREIGN KEY (chart_of_accounts_id) REFERENCES chart_of_accounts (id) ON DELETE CASCADE,
    CONSTRAINT uk_ledger_account_chart_number UNIQUE (chart_of_accounts_id, number)
);

-- Löschen eines Kontenplans entfernt nur die Zuordnung am Konto.
ALTER TABLE account ADD COLUMN chart_of_accounts_id BIGINT;
ALTER TABLE account ADD CONSTRAINT fk_account_chart
    FOREIGN KEY (chart_of_accounts_id) REFERENCES chart_of_accounts (id) ON DELETE SET NULL;

-- Sachkonto je Umsatz, bewusst ohne Fremdschlüssel: Nummern lassen sich auch eingeben, wenn sie im
-- Kontenplan des Bankkontos fehlen; die Nummern bleiben auch beim Löschen eines Plans erhalten.
ALTER TABLE booking_entry ADD COLUMN ledger_account_number VARCHAR(10);
