-- Amazon-Bestellungen je Zugang (aus „Meine Bestellungen“) mit ihren Artikeln. Die Zahlungen stehen als Umsätze des
-- Amazon-Kontos in booking_entry (Bankreferenz = Bestellnummer); die Artikel gehen nicht in den Fingerprint ein.
-- Ein erneuter Abruf ersetzt die Angaben einer Bestellung. Löschen des Zugangs entfernt alles.
CREATE SEQUENCE amazon_order_seq START WITH 1 INCREMENT BY 50;
CREATE TABLE amazon_order (
    id             BIGINT         NOT NULL PRIMARY KEY,
    bank_access_id BIGINT         NOT NULL,
    order_id       VARCHAR(40)    NOT NULL,
    order_date     DATE,
    total          DECIMAL(19, 2),
    currency       VARCHAR(3),
    status         VARCHAR(255),
    fetched_at     TIMESTAMP      NOT NULL,
    CONSTRAINT fk_amazon_order_access FOREIGN KEY (bank_access_id) REFERENCES bank_access (id) ON DELETE CASCADE,
    CONSTRAINT uq_amazon_order UNIQUE (bank_access_id, order_id)
);

CREATE TABLE amazon_order_item (
    amazon_order_id BIGINT        NOT NULL,
    position        INT           NOT NULL,
    title           VARCHAR(1000) NOT NULL,
    quantity        INT           NOT NULL,
    PRIMARY KEY (amazon_order_id, position),
    CONSTRAINT fk_amazon_order_item_order FOREIGN KEY (amazon_order_id) REFERENCES amazon_order (id) ON DELETE CASCADE
);
