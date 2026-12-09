-- Regeln für die Sachkonten-Zuordnung (Import-Filter „Sachkonten-Regeln“). Ohne Bankkonto gilt eine Regel
-- für alle Konten; mit Bankkonto nur dort. Löschen des Bankkontos entfernt seine Regeln.
CREATE SEQUENCE ledger_rule_seq START WITH 1 INCREMENT BY 50;
CREATE TABLE ledger_rule (
    id                    BIGINT       NOT NULL PRIMARY KEY,
    position              INT          NOT NULL,
    name                  VARCHAR(255),
    account_id            BIGINT,
    field                 VARCHAR(20)  NOT NULL,
    operator              VARCHAR(20)  NOT NULL,
    pattern               VARCHAR(500) NOT NULL,
    direction             VARCHAR(10)  NOT NULL,
    ledger_account_number VARCHAR(10)  NOT NULL,
    enabled               BOOLEAN      NOT NULL,
    CONSTRAINT fk_ledger_rule_account FOREIGN KEY (account_id) REFERENCES account (id) ON DELETE CASCADE
);
