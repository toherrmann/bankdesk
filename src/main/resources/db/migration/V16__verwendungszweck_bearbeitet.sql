-- Verwendungszweck von Hand bearbeitet (Detaildialog eines Umsatzes): Der Import-Filter „Verwendungszweck
-- aufbereiten“ überschreibt display_purpose dann nicht mehr. Das Original purpose bleibt für den Fingerprint.
ALTER TABLE booking_entry ADD COLUMN purpose_edited BOOLEAN DEFAULT FALSE NOT NULL;
