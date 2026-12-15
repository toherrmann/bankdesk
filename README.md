# BankDesk

Open-Source-Desktop-Anwendung für Online-Banking (Kontostand und Umsaetze vorerst) in Java.
Die Implementierung basiert auf dem hbci4j-Projekt (Dank an Olaf Willuhn und die hbci4j-Community).
Es wurde Claude benutzt. 

**Status:** Konten/Salden, Umsatzansicht mit Filter und Überweisungen (auch als Echtzeitüberweisung) sind gegen eine Mock-Bank umgesetzt. Konten, Salden und Umsätze sind gegen echte Banken geprüft (DKB, Deutsche Bank, Commerzbank, flatex); ebenso die Freigabe per pushTAN (DKB), photoTAN (Commerzbank) und BestSign (Deutsche Bank). Überweisungen und Empfängerprüfung noch nicht. Details: `.claude/rules/architektur-0.md`.

Umsätze lassen sich zusätzlich aus CSV-Dateien importieren (z. B. ältere Umsätze aus dem Export des Online-Bankings, wenn die Bank per FinTS nur 90 Tage liefert). Erkannt werden das BankDesk-Standardformat (`Buchungstag;Valuta;Betrag;Währung;Empfänger/Auftraggeber;IBAN;Verwendungszweck;Kategorie;Sachkonto`) und über eine Spaltenzuordnung die Exporte der Banken. Übernommen werden nur Tage, an denen das Konto noch keine Umsätze hat.

Regeln (Bereich „Regeln“) ordnen neuen Umsätzen beim Abruf und Import automatisch ein Sachkonto zu, z. B. „Verwendungszweck enthält Miete → 4210“; sie gelten für alle Konten oder nur für ein Bankkonto und lassen sich nachträglich auf vorhandene Umsätze anwenden. Technisch gehören sie zu einer erweiterbaren Kette von Import-Filtern; ein weiterer Filter bereitet den Verwendungszweck auf (ohne SEPA-Kürzel wie `SVWZ+` oder `EREF+NOTPROVIDED`, Referenzen und Mandat im Detaildialog).

Beim Anlegen eines Bank-Zugangs schlägt BankDesk Bankname und FinTS-URL anhand der BLZ (oder einer eingefügten IBAN) vor – aus der Bankliste `blz.properties` von hbci4j, wie in Hibiscus. Die URL bitte trotzdem mit den Angaben der Bank vergleichen.

## Technik

- Java 27, Gradle (Kotlin DSL)
- JavaFX 27 (UI)
- Spring Boot 4 (Dependency Injection, Spring Data JPA)
- H2 (lokale Datei-Datenbank unter `./data`)
- hbci4j (FinTS/HBCI-Anbindung, LGPL 2.1)

## Starten

```
./gradlew bootRun                                          # mit Mock-Bank (Testdaten, Datenbank data/bankdesk-test)
./gradlew bootRun --args='--spring.profiles.active=fints'  # mit echter FinTS-Anbindung (Datenbank data/bankdesk)
./gradlew test                                             # Tests (TestFX-Tests laufen headless)
```

## Aufbau

```
de.bankdesk
 |- BankDeskApplication   Einstieg (startet JavaFX)
 |- FxApplication         startet den Spring-Kontext und das Hauptfenster
 |- ui                    JavaFX-Controller, Dialoge, BankTaskRunner (FXML unter resources/fxml, Stylesheet unter resources/css)
 |- service               Fachlogik: Zugänge, Kontenabruf, Umsätze/Filter, Überweisungen
 |- domain                JPA-Entitaeten (BankAccess, Account, BookingEntry, Transfer), Iban, Amounts
 |- repo                  Spring-Data-Repositories (Schema über Flyway, resources/db/migration)
 |- bank                  BankConnector-Interface; bank.fints (hbci4j), bank.mock (Testdaten)
```

## Sicherheit

- Die PIN wird nach der ersten korrekten Eingabe im Schlüsselbund des Systems gespeichert (Linux Secret Service,
  macOS Keychain, Windows Credential Manager), nie in der Datenbank; abwählbar im PIN-Dialog, löschbar unter
  „Bank-Zugänge“. Lehnt die Bank sie ab, wird sie gelöscht und neu abgefragt. Die TAN wird nie gespeichert.
  PIN und TAN werden nie geloggt.
- `data/`, Passport-Dateien und `application-local.properties` stehen in `.gitignore`.
- Log-Dateien liegen unter `log/` (rotierend, 30 Tage); PIN und TAN werden nie geloggt.
- Das H2-Passwort kommt aus der Umgebungsvariable `BANKDESK_DB_PASSWORD`. Ist sie nicht gesetzt, fragt BankDesk beim
  Start ein Masterpasswort ab (beim ersten Start wird es festgelegt). Es wird nie gespeichert und lässt sich nicht
  wiederherstellen. Datenbanken, die ohne die Variable angelegt wurden, haben das frühere Standardpasswort `change-me`.
- Die FinTS-Produktregistrierung der Deutschen Kreditwirtschaft gehört nicht ins Repository. Sie steht lokal in
  `./application-local.properties` (`bankdesk.fints.product-id=…`, wird automatisch eingelesen) oder in der
  Umgebungsvariable `BANKDESK_FINTS_PRODUCT_ID`. Ohne sie nutzt hbci4j seine Test-Registrierung.
- Die Passport-Datei je Zugang (`data/passports/`) ist mit der PIN verschlüsselt. Lässt sie sich nach einer
  PIN-Änderung nicht mehr öffnen: Bereich „Bank-Zugänge“ → „Lokale Daten zurücksetzen …“.
- Die Datenbankdatei ist noch nicht verschluesselt (geplant).

# Design & Layout
- Ikonlin, FontAwseome: https://kordamp.org/ikonli/cheat-sheet-fontawesome5.html

## Offene Punkte

- Überweisung, Echtzeitüberweisung und Empfängerprüfung gegen echte Banken prüfen (noch mit "UNGEPRÜFT" markierte Annahmen in `FinTsBankConnector` und `BankDeskHbciCallback`)
- Umsatzabruf gegen echte Banken pruefen (insb. Datenmapping nach `BookingEntry`)
- QR-TAN und TAN-Medien-Auswahl gegen echte Banken prüfen (photoTAN, pushTAN und BestSign sind geprüft)
- Datenbankverschluesselung
- Lizenz waehlen (hbci4j ist LGPL 2.1, das ist bei der Wahl zu beachten)
