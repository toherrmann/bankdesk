-- Import-Filter „Verwendungszweck aufbereiten“: Originalzeilen (MT940) und der aufbereitete Verwendungszweck mit den
-- Angaben des strukturierten SEPA-Verwendungszwecks. Das Original (purpose) bleibt für den Fingerprint unverändert.
ALTER TABLE booking_entry ADD COLUMN purpose_lines VARCHAR(2000);
ALTER TABLE booking_entry ADD COLUMN display_purpose VARCHAR(2000);
ALTER TABLE booking_entry ADD COLUMN end_to_end_ref VARCHAR(140);
ALTER TABLE booking_entry ADD COLUMN customer_ref VARCHAR(140);
ALTER TABLE booking_entry ADD COLUMN mandate_ref VARCHAR(140);
ALTER TABLE booking_entry ADD COLUMN creditor_id VARCHAR(140);
ALTER TABLE booking_entry ADD COLUMN ultimate_debtor VARCHAR(140);
ALTER TABLE booking_entry ADD COLUMN ultimate_creditor VARCHAR(140);
