-- Schema, wie es bis zur Einführung von Flyway von Hibernate (ddl-auto: update) angelegt wurde.
-- Bestehende Datenbanken werden auf Version 1 gesetzt (baseline-on-migrate) und überspringen dieses Skript.

CREATE SEQUENCE account_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE bank_access_seq START WITH 1 INCREMENT BY 50;
CREATE SEQUENCE booking_entry_seq START WITH 1 INCREMENT BY 50;

CREATE TABLE bank_access (
    id           BIGINT NOT NULL PRIMARY KEY,
    bank_code    VARCHAR(255),
    fints_url    VARCHAR(255),
    name         VARCHAR(255),
    user_id      VARCHAR(255),
    hbci_version VARCHAR(255),
    pin          VARCHAR(255),
    tan_method   VARCHAR(255)
);

CREATE TABLE account (
    id   BIGINT NOT NULL PRIMARY KEY,
    bic  VARCHAR(255),
    iban VARCHAR(255),
    name VARCHAR(255)
);

CREATE TABLE booking_entry (
    id           BIGINT NOT NULL PRIMARY KEY,
    amount       NUMERIC(38, 2),
    booking_date DATE,
    counterparty VARCHAR(255),
    currency     VARCHAR(255),
    purpose      VARCHAR(255),
    account_id   BIGINT NOT NULL
);

ALTER TABLE booking_entry ADD CONSTRAINT FKAL6JD438APRA9I572LYOU1VC5
    FOREIGN KEY (account_id) REFERENCES account (id);
