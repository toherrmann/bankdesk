-- Für ein Konto freigeschaltete Geschäftsvorfälle laut UPD (Segmentcodes, kommagetrennt; NULL = unbekannt) und
-- Kennzeichen der Echtzeitüberweisung im Überweisungsprotokoll.
ALTER TABLE account ADD COLUMN allowed_jobs VARCHAR(1000);
ALTER TABLE transfer ADD COLUMN instant BOOLEAN DEFAULT FALSE NOT NULL;
