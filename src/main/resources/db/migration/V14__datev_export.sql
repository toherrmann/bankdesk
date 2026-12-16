-- DATEV-Export: Sachkonto des Bankkontos (Gegenkonto der Buchungen) und die zuletzt verwendeten Exportangaben je
-- Bankkonto (Beraternummer, Mandantennummer, Exportordner), damit der Dialog sie vorbelegt.
ALTER TABLE account ADD COLUMN ledger_account_number VARCHAR(10);
ALTER TABLE account ADD COLUMN datev_consultant_number VARCHAR(7);
ALTER TABLE account ADD COLUMN datev_client_number VARCHAR(5);
ALTER TABLE account ADD COLUMN datev_export_dir VARCHAR(1000);
