-- Kontoart eines PSD2-Zugangs (psu_type bei Enable Banking). Vorhandene Zugänge wurden als Geschäftskonto freigegeben.
ALTER TABLE bank_access ADD COLUMN psd2_psu_type VARCHAR(10);
UPDATE bank_access SET psd2_psu_type = 'BUSINESS' WHERE access_type = 'PSD2';

-- Konten ohne IBAN aus PSD2 (z. B. PayPal) haben als Kennung eine E-Mail-Adresse oder den identification_hash von
-- Enable Banking; 34 Zeichen (Kartennummer) reichen dafür nicht.
ALTER TABLE account ALTER COLUMN account_number SET DATA TYPE VARCHAR(200);
