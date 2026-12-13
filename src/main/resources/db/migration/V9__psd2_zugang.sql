-- Zugangsart (FinTS oder PSD2 über Enable Banking) und die PSD2-Angaben eines Zugangs. Der private Schlüssel
-- liegt nie hier, sondern im Schlüsselbund. Die Session ist ohne den Schlüssel nicht nutzbar.
ALTER TABLE bank_access ADD COLUMN access_type VARCHAR(10) DEFAULT 'FINTS' NOT NULL;
ALTER TABLE bank_access ADD COLUMN psd2_application_id VARCHAR(255);
ALTER TABLE bank_access ADD COLUMN psd2_aspsp_name VARCHAR(255);
ALTER TABLE bank_access ADD COLUMN psd2_aspsp_country VARCHAR(2);
ALTER TABLE bank_access ADD COLUMN psd2_redirect_url VARCHAR(500);
ALTER TABLE bank_access ADD COLUMN psd2_session_id VARCHAR(255);
ALTER TABLE bank_access ADD COLUMN psd2_valid_until TIMESTAMP;

-- BLZ, Benutzerkennung und FinTS-URL gibt es nur bei FinTS; Pflicht nur noch dort (prüft BankAccessService).
ALTER TABLE bank_access ALTER COLUMN bank_code SET NULL;
ALTER TABLE bank_access ALTER COLUMN user_id SET NULL;
ALTER TABLE bank_access ALTER COLUMN fints_url SET NULL;
