-- Daueraufträge und vorgemerkte Terminüberweisungen je Konto, wie zuletzt von der Bank abgerufen. Jeder Abruf ersetzt
-- den Bestand des Kontos; Anlegen, Ändern und Löschen passen ihn bis zum nächsten Abruf an. Löschen des Kontos
-- entfernt beides.
CREATE SEQUENCE standing_order_seq START WITH 1 INCREMENT BY 50;
CREATE TABLE standing_order (
    id             BIGINT         NOT NULL PRIMARY KEY,
    account_id     BIGINT         NOT NULL,
    order_id       VARCHAR(100),
    recipient_name VARCHAR(255),
    recipient_iban VARCHAR(34),
    recipient_bic  VARCHAR(11),
    amount         DECIMAL(19, 2),
    currency       VARCHAR(3),
    purpose        VARCHAR(255),
    first_date     DATE,
    time_unit      VARCHAR(10)    NOT NULL,
    turnus         INT            NOT NULL,
    execution_day  INT            NOT NULL,
    last_date      DATE,
    next_date      DATE,
    can_change     BOOLEAN        NOT NULL DEFAULT TRUE,
    can_delete     BOOLEAN        NOT NULL DEFAULT TRUE,
    CONSTRAINT fk_standing_order_account FOREIGN KEY (account_id) REFERENCES account (id) ON DELETE CASCADE
);
CREATE INDEX ix_standing_order_account ON standing_order (account_id);

CREATE SEQUENCE scheduled_transfer_seq START WITH 1 INCREMENT BY 50;
CREATE TABLE scheduled_transfer (
    id             BIGINT         NOT NULL PRIMARY KEY,
    account_id     BIGINT         NOT NULL,
    order_id       VARCHAR(100),
    recipient_name VARCHAR(255),
    recipient_iban VARCHAR(34),
    recipient_bic  VARCHAR(11),
    amount         DECIMAL(19, 2),
    currency       VARCHAR(3),
    purpose        VARCHAR(255),
    execution_date DATE,
    can_delete     BOOLEAN        NOT NULL DEFAULT TRUE,
    CONSTRAINT fk_scheduled_transfer_account FOREIGN KEY (account_id) REFERENCES account (id) ON DELETE CASCADE
);
CREATE INDEX ix_scheduled_transfer_account ON scheduled_transfer (account_id);

-- Stand des Auftragsbestands (NULL = nie abgerufen)
ALTER TABLE account ADD COLUMN orders_fetched_at TIMESTAMP;

-- Protokoll: Art des Auftrags und Turnus eines Dauerauftrags als Text
ALTER TABLE transfer ADD COLUMN kind VARCHAR(40) DEFAULT 'UEBERWEISUNG' NOT NULL;
ALTER TABLE transfer ADD COLUMN schedule VARCHAR(255);
