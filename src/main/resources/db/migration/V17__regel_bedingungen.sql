-- Sachkonten-Regeln mit mehreren Bedingungen (alle müssen passen). Bisher hatte jede Regel genau eine Bedingung in
-- den Spalten field/operator/pattern; sie wird als erste Bedingung (position 0) übernommen.
CREATE TABLE ledger_rule_condition (
    rule_id  BIGINT       NOT NULL,
    position INT          NOT NULL,
    field    VARCHAR(20)  NOT NULL,
    operator VARCHAR(20)  NOT NULL,
    pattern  VARCHAR(500) NOT NULL,
    PRIMARY KEY (rule_id, position),
    CONSTRAINT fk_ledger_rule_condition_rule FOREIGN KEY (rule_id) REFERENCES ledger_rule (id) ON DELETE CASCADE
);

INSERT INTO ledger_rule_condition (rule_id, position, field, operator, pattern)
SELECT id, 0, field, operator, pattern FROM ledger_rule;

ALTER TABLE ledger_rule DROP COLUMN field;
ALTER TABLE ledger_rule DROP COLUMN operator;
ALTER TABLE ledger_rule DROP COLUMN pattern;
