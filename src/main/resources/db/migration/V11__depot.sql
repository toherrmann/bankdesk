-- Depot: Wertpapierbestand je Abruftag (Stichtag) und Wertpapierumsätze. Ein Abruf am selben Tag ersetzt den Bestand
-- dieses Tages; Umsätze werden über ihren Fingerprint nur einmal gespeichert. Löschen des Kontos entfernt beides.
CREATE SEQUENCE depot_position_seq START WITH 1 INCREMENT BY 50;
CREATE TABLE depot_position (
    id             BIGINT         NOT NULL PRIMARY KEY,
    account_id     BIGINT         NOT NULL,
    snapshot_date  DATE           NOT NULL,
    isin           VARCHAR(12),
    wkn            VARCHAR(12),
    name           VARCHAR(255),
    quantity       DECIMAL(19, 6),
    quantity_unit  VARCHAR(10),
    price          DECIMAL(19, 6),
    price_percent  BOOLEAN        NOT NULL DEFAULT FALSE,
    price_currency VARCHAR(3),
    price_time     TIMESTAMP,
    market_value   DECIMAL(19, 2),
    value_currency VARCHAR(3),
    cost_price     DECIMAL(19, 6),
    CONSTRAINT fk_depot_position_account FOREIGN KEY (account_id) REFERENCES account (id) ON DELETE CASCADE
);
CREATE INDEX ix_depot_position_snapshot ON depot_position (account_id, snapshot_date);

CREATE SEQUENCE depot_transaction_seq START WITH 1 INCREMENT BY 50;
CREATE TABLE depot_transaction (
    id           BIGINT         NOT NULL PRIMARY KEY,
    account_id   BIGINT         NOT NULL,
    trade_date   DATE           NOT NULL,
    value_date   DATE,
    isin         VARCHAR(12),
    wkn          VARCHAR(12),
    name         VARCHAR(255),
    quantity     DECIMAL(19, 6),
    amount       DECIMAL(19, 2),
    currency     VARCHAR(3),
    counterparty VARCHAR(255),
    details      VARCHAR(2000),
    reference    VARCHAR(255),
    cancelled    BOOLEAN        NOT NULL DEFAULT FALSE,
    fingerprint  VARCHAR(64)    NOT NULL,
    CONSTRAINT fk_depot_transaction_account FOREIGN KEY (account_id) REFERENCES account (id) ON DELETE CASCADE,
    CONSTRAINT uk_depot_transaction_fingerprint UNIQUE (account_id, fingerprint)
);
