-- Elektronische Kontoauszüge (PDF): die Datei liegt im Archivordner (bankdesk.statements.dir), hier je Auszug die
-- Angaben der Bank, der Pfad relativ zum Archivordner und die Prüfsumme (keine Duplikate je Konto). receipt ist die
-- Empfangsquittung, die beim nächsten Abruf an die Bank geht (NULL = keine nötig oder schon gesendet).
CREATE SEQUENCE account_statement_seq START WITH 1 INCREMENT BY 50;
CREATE TABLE account_statement (
    id               BIGINT        NOT NULL PRIMARY KEY,
    account_id       BIGINT        NOT NULL,
    statement_year   INT,
    statement_number INT,
    start_date       DATE,
    end_date         DATE,
    created_date     DATE,
    bank_file_name   VARCHAR(256),
    file_path        VARCHAR(500)  NOT NULL,
    sha256           VARCHAR(64)   NOT NULL,
    size             BIGINT        NOT NULL,
    fetched_at       TIMESTAMP     NOT NULL,
    receipt          VARBINARY(65535),
    CONSTRAINT fk_account_statement_account FOREIGN KEY (account_id) REFERENCES account (id) ON DELETE CASCADE,
    CONSTRAINT uq_account_statement_sha256 UNIQUE (account_id, sha256)
);

-- Stand der Kontoauszüge (NULL = nie abgerufen)
ALTER TABLE account ADD COLUMN statements_fetched_at TIMESTAMP;
