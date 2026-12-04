# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Projekt

BankDesk ist eine JavaFX-Desktop-Anwendung für deutsches Online-Banking (vorerst Kontostand und Umsätze) über FinTS/HBCI mit hbci4j. Vorhanden: Bank-Zugänge verwalten, Konten und Salden abrufen, Umsatzansicht mit Filter und Summen, Überweisungen mit Bestätigungsansicht, Empfängerprüfung und TAN. Entwickelt wird gegen eine **Mock-Bank**; Konten, Salden und Umsätze (MT940) sind **gegen echte Banken geprüft** (DKB, Deutsche Bank, Commerzbank, flatex), ebenso die Freigabe per pushTAN, photoTAN und BestSign; Überweisungen und Empfängerprüfung **noch nicht**. Code-Kommentare, UI-Texte, Exceptions und die README sind auf Deutsch; neuer Code soll dabei bleiben.

Technik: Java 27 (Gradle-Toolchain), Gradle 9 mit Kotlin DSL, JavaFX 27 (`javafx.controls`, `javafx.fxml`), Spring Boot 4 (DI + Spring Data JPA, kein Webserver), H2-Datei-Datenbank mit Flyway, Lombok, hbci4j-core 4.1.8 (LGPL 2.1), Ikonli 12 mit FontAwesome-5-Pack für Icons, Tests mit JUnit 5, Mockito und TestFX.

## Geplante Features

In dieser Reihenfolge; 1–5 sind gegen die Mock-Bank umgesetzt:

1. Konten eines Bank-Zugangs abrufen und speichern
2. Zugangs-Dialog um die zugehörigen Konten erweitern (Bezeichnung, Saldo)
3. TAN-Dialog als wiederverwendbare Komponente (TAN-Eingabe, App-Freigabe/pushTAN)
4. Kontoansicht mit Umsätzen und Filterbereich (4a: Abruf + Duplikaterkennung, 4b: Ansicht)
5. Überweisungsdialog mit Bestätigungsansicht und TAN
6. Echte FinTS-Anbindung vollständig machen und gegen reale Banken prüfen (in Arbeit: Abrufe und TAN-Freigabe geprüft, Überweisung/Empfängerprüfung offen)

## Befehle

```
./gradlew bootRun                                         # Anwendung starten (Mock-Bank)
./gradlew bootRun --args='--spring.profiles.active=fints' # mit echter FinTS-Anbindung
./gradlew bootRun --args='--spring.profiles.active=dev'   # Dev-Profil (H2 AUTO_SERVER=TRUE, externe Tools können die DB bei laufender App öffnen); kombinierbar: dev,fints
./gradlew build                                           # kompilieren + testen
./gradlew test                                            # alle Tests
./gradlew test --tests 'de.bankdesk.SomeTest'             # einzelne Testklasse (JUnit 5)
```

Bevor eine Aufgabe als abgeschlossen gilt, müssen alle Tests grün sein. GitHub Actions (`.github/workflows/build.yml`) führt `./gradlew build` bei jedem PR und Push auf `master` aus. Die TestFX-Tests (`src/test/java/de/bankdesk/ui`) laufen headless über die eingebaute Headless-Plattform von JavaFX (`glass.platform=Headless`, `testfx.robot=glass` in `build.gradle.kts`) und brauchen kein Display; `testfx.headless` nicht setzen, das verlangt Monocle. Repository- und Service-Tests laufen mit `@DataJpaTest` gegen eine In-Memory-H2, deren Schema Flyway aufbaut (`src/test/resources/application.yaml`). Das H2-Passwort kommt aus der Umgebungsvariable `BANKDESK_DB_PASSWORD`, ohne sie aus dem Masterpasswort-Dialog beim Start (ältere Datenbanken haben das frühere Standardpasswort `change-me`); die Datenbank liegt unter `./data/bankdesk.mv.db`.



## Regeln

- Geldbeträge immer als `BigDecimal`, nie `double`/`float`.
- Datumswerte als `LocalDate` bzw. `LocalDateTime`.
- Netzwerk- und Bankaufrufe laufen in einem JavaFX-`Task` im Hintergrund, nie im UI-Thread. UI-Änderungen nur über den FX-Application-Thread.
- Jeder Bankaufruf zeigt Fortschritt an und meldet Fehler in einem Dialog.
- Beim erneuten Abruf von Umsätzen dürfen keine Duplikate gespeichert werden (mit Tests absichern).
- IBANs werden per Prüfsumme validiert.
- Überweisungen nur nach einer Bestätigungsansicht mit allen Daten und anschließender TAN.
- Annahmen über das Verhalten von hbci4j, die noch nicht gegen eine echte Bank geprüft sind, sind mit `UNGEPRÜFT`-Kommentaren markiert (in `FinTsBankConnector` und `BankDeskHbciCallback`); neue ungeprüfte Annahmen ebenso markieren. Bestätigte Annahmen werden zu `GEPRÜFT (<Bank>, <Datum>)` mit der Beobachtung.
- Eine Lizenz ist noch nicht gewählt; dabei ist die LGPL 2.1 von hbci4j zu beachten.
- Wir benutzen Lombok für die Getter- und Setter-Methoden. 
- Logging über SLF4J mit Lombok `@Slf4j` (Logback aus Spring Boot, konfiguriert in `application.yaml`). Log-Dateien landen in `./log/bankdesk.log` (rotierend); im Profil `dev` loggt `de.bankdesk` auf DEBUG.
- Für IBAN-Funktionalität verwenden wir die Library iban-commons.
- Abhängigkeiten hält Renovate aktuell (`renovate.json`, wöchentlich, Major-Updates erst nach Freigabe im Dependency Dashboard). Versionen stehen als `val …Version` oben in `build.gradle.kts`; die JavaFX-Version erkennt Renovate über einen Regex-Manager auf `val javaFxVersion`. hbci4j-Updates vor dem Merge gegen eine echte Bank prüfen.
- Oberfläche im Stil von faktura: blaue Kopfzeile mit Navigation, Sand-Hintergrund, orange Aktions-Buttons mit Icon. Icons nur über Ikonli-`FontIcon` (`fas-…`), Farben nur über die Variablen auf `.root` in `css/bankdesk.css`, kein Inline-`style`.


## Arbeitsweise mit Claude

- Größere Features zuerst im Plan Mode planen, Plan freigeben lassen, dann umsetzen.
- Nach jedem Feature: Selbst-Review auf Fehler, Thread-Probleme und Verstöße gegen diese Datei.
- Neue Erkenntnisse und Konventionen hier ergänzen.
