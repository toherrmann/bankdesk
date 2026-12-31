# Datensicherung: Aufbau und Dateiformat

BankDesk sichert über **Datensicherung …** (Statusleiste unten rechts) alle Daten in eine Datei und spielt sie wieder
zurück. Dieses Dokument beschreibt Formatversion 1, damit sich eine Sicherung auch ohne BankDesk auswerten lässt.

## Datei

Ein ZIP (`.zip`), in der Vorgabe mit einem eigenen Passwort verschlüsselt (`.zip.enc`):

| Eintrag | Inhalt |
|---|---|
| `LIESMICH.txt` | Kurzbeschreibung |
| `daten/<tabelle>.json` | je Tabelle der Datenbank: `table`, `columns` (Name und SQL-Typ), `rows` (ein Datensatz je Zeile) |
| `kontoauszuege/<Pfad>` | elektronische Kontoauszüge als PDF, Pfad wie `file_path` in `account_statement` |
| `manifest.json` | `format`, `formatVersion`, `schemaVersion`, `appVersion`, `createdAt`, `database`, `files` (Größe und SHA-256 je Datei), `tables` (Zeilenzahl) |

Alles in UTF-8. Beträge stehen als Text mit Dezimalpunkt (`"-12.50"`), Datum und Zeit nach ISO 8601, Binärdaten in
Base64, leere Werte als `null`.

**Nicht enthalten:** PINs und PSD2-Schlüssel (nur im Schlüsselbund des Systems), Masterpasswort, hbci4j-Passports,
Programmeinstellungen, Fensteransicht und Logs.

## Verschlüsselung

Das Format von `openssl enc`: `Salted__`, 8 Byte Salz, AES-256-CBC; Schlüssel und IV aus PBKDF2-HMAC-SHA256 mit
600 000 Runden. So lässt sich eine Sicherung ohne BankDesk öffnen (openssl fragt nach dem Passwort):

```
openssl enc -d -aes-256-cbc -pbkdf2 -iter 600000 -md sha256 -in SICHERUNG.zip.enc -out SICHERUNG.zip
```

## Zurückspielen in spätere Versionen

Die Sicherung enthält die Tabellen im Schema ihrer Zeit (`schemaVersion` = Flyway-Version). Beim Zurückspielen baut
BankDesk dieses Schema in einer Datenbank im Arbeitsspeicher auf, fügt die Daten ein und lässt die weiteren Migrationen
darüberlaufen, dieselben wie bei einem Update. Erst das fertige Ergebnis ersetzt in einer Transaktion die Daten der
echten Datenbank; scheitert etwas, bleibt sie unverändert. Vorher legt BankDesk eine Kopie der bisherigen Datenbank
unter `data/vor-wiederherstellung` ab (verschlüsselt mit dem Masterpasswort, die letzten drei bleiben).

Eine Sicherung aus einer neueren Version lehnt BankDesk ab.

## Regeln für Entwickler

- Migrationen unter `src/main/resources/db/migration` nie ändern oder löschen: Alte Sicherungen brauchen sie.
- Die Referenzdateien `src/test/resources/backup/referenz-*` nie neu erzeugen oder löschen. Sie beweisen, dass sich alte
  Sicherungen weiter zurückspielen lassen. Bei einem neuen Format weitere ergänzen
  (`BANKDESK_WRITE_BACKUP_REFERENCE=true`, `BackupServiceTest.referenzdateienErzeugen` mit neuem Dateinamen).
- Neue Tabellen und Spalten sind automatisch in der Sicherung. Ein neuer SQL-Typ braucht einen Eintrag in `BackupTables`.
- `formatVersion` nur erhöhen, wenn alte Leser die Datei falsch verstehen würden; den Leser für alte Versionen behalten.
  Die Rundenzahl der Verschlüsselung steht nicht in der Datei und bleibt deshalb fest.
