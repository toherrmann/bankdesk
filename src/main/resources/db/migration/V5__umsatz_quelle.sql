-- Quelle eines Umsatzes: Bankabruf (FinTS) oder CSV-Import. Ein Buchungstag stammt immer aus genau einer
-- Quelle, damit sich Bank- und Importdaten nicht doppeln (siehe BookingImportService, AccountSyncService).
ALTER TABLE booking_entry ADD COLUMN source VARCHAR(10) DEFAULT 'BANK' NOT NULL;
