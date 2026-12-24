-- Suchen und Ersetzen im Verwendungszweck: mit Suchmuster ist ledger_rule.purpose die Ersetzung
ALTER TABLE ledger_rule ADD COLUMN purpose_pattern VARCHAR(500);
