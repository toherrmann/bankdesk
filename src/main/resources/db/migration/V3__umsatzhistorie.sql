-- Merkt sich je Konto, ob die Umsätze schon so weit zurück abgerufen wurden, wie die Bank sie liefert.
-- Bestehende Konten haben nur die letzten 90 Tage und holen den Rest beim nächsten Abruf einmalig nach.
ALTER TABLE account ADD COLUMN booking_history_complete BOOLEAN DEFAULT FALSE NOT NULL;
