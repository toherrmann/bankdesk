-- E-Mail-Adresse der Gegenpartei (PSD2, z. B. PayPal: creditor/debtor.contact_details.email_address).
-- Nicht Teil des Fingerprints; ein erneuter Abruf trägt sie für gespeicherte Umsätze nach.
ALTER TABLE booking_entry ADD COLUMN counterparty_email VARCHAR(320);
