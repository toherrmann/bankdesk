# BankDesk

Open-Source-Desktop-Anwendung für Online-Banking (Kontostand und Umsaetze vorerst) in Java.
Die Implementierung basiert auf dem hbci4j-Projekt (Dank an Olaf Willuhn und die hbci4j-Community).
Es wurde Claude benutzt. 

**Status:** fruehes Geruest, Bankanbindung ist teilweise umgesetzt (Verbindungstest und Umsatzabruf), aber noch nicht gegen echte Banken validiert. 

## Technik

- Java 25, Gradle (Kotlin DSL)
- JavaFX 25 (UI)
- Spring Boot 4 (Dependency Injection, Spring Data JPA)
- H2 (lokale Datei-Datenbank unter `./data`)
- hbci4j (FinTS/HBCI-Anbindung, LGPL 2.1)

## Starten

```
gradle wrapper      # einmalig, erzeugt gradlew
./gradlew bootRun
```

## Aufbau

```
de.bankdesk
 |- BankDeskApplication   Einstieg (startet JavaFX)
 |- FxApplication         startet den Spring-Kontext und das Hauptfenster
 |- ui                    JavaFX-Controller, DialogService (FXML unter resources/fxml, Stylesheet unter resources/css)
 |- domain                JPA-Entitaeten (BankAccess, Account, BookingEntry)
 |- repo                  Spring-Data-Repositories
 |- fints                 BankConnector-Interface + FinTS-Implementierung (hbci4j)
```

## Sicherheit

- Zugangsdaten (PIN, TAN) werden nicht gespeichert und nicht geloggt.
- `data/`, Passport-Dateien und `application-local.properties` stehen in `.gitignore`.
- Das H2-Passwort wird ueber die Umgebungsvariable `BANKDESK_DB_PASSWORD` gesetzt.
- Die Datenbankdatei ist noch nicht verschluesselt (geplant).

## Offene Punkte

- FinTS-Verbindungstest gegen eine echte Bank pruefen (mit "UNGEPRUEFT" markierte Annahmen in `FinTsBankConnector` und `BankDeskHbciCallback`)
- Umsatzabruf gegen echte Banken pruefen (insb. Datenmapping nach `BookingEntry`), Produktregistrierung bei der DK
- photoTAN, QR-TAN und decoupled-Verfahren (derzeit nicht bzw. nur eingeschraenkt unterstuetzt)
- FinTS-URL anhand der BLZ vorschlagen (Bankliste von hbci4j)
- Datenbankverschluesselung
- Lizenz waehlen (hbci4j ist LGPL 2.1, das ist bei der Wahl zu beachten)
