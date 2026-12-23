-- Regeln setzen auch den Verwendungszweck (wie eine Änderung von Hand im Detaildialog). purpose NULL = Zweck
-- unverändert lassen; das Sachkonto ist dann optional (Regel nur für den Zweck).
ALTER TABLE ledger_rule ADD COLUMN purpose VARCHAR(2000);
ALTER TABLE ledger_rule ALTER COLUMN ledger_account_number SET NULL;
