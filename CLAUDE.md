# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Projekt

BankDesk ist eine JavaFX-Desktop-Anwendung für deutsches Online-Banking (vorerst Kontostand und Umsätze) über FinTS/HBCI mit hbci4j. Vorhanden: Bank-Zugänge verwalten, Konten und Salden abrufen, Umsatzansicht mit Filter und Summen, Überweisungen mit Bestätigungsansicht, Empfängerprüfung und TAN. Entwickelt wird gegen eine **Mock-Bank**; die FinTS-Anbindung ist **nicht gegen echte Banken validiert**. Code-Kommentare, UI-Texte, Exceptions und die README sind auf Deutsch; neuer Code soll dabei bleiben.

Technik: Java 27 (Gradle-Toolchain), Gradle 9 mit Kotlin DSL, JavaFX 27 (`javafx.controls`, `javafx.fxml`), Spring Boot 4 (DI + Spring Data JPA, kein Webserver), H2-Datei-Datenbank mit Flyway, Lombok, hbci4j-core 4.1.8 (LGPL 2.1), Tests mit JUnit 5, Mockito und TestFX.

## Geplante Features

In dieser Reihenfolge; 1–5 sind gegen die Mock-Bank umgesetzt:

1. Konten eines Bank-Zugangs abrufen und speichern
2. Zugangs-Dialog um die zugehörigen Konten erweitern (Bezeichnung, Saldo)
3. TAN-Dialog als wiederverwendbare Komponente (TAN-Eingabe, App-Freigabe/pushTAN)
4. Kontoansicht mit Umsätzen und Filterbereich (4a: Abruf + Duplikaterkennung, 4b: Ansicht)
5. Überweisungsdialog mit Bestätigungsansicht und TAN
6. Echte FinTS-Anbindung vollständig machen und gegen reale Banken prüfen (zuletzt, offen)

## Befehle

```
./gradlew bootRun                                         # Anwendung starten (Mock-Bank)
./gradlew bootRun --args='--spring.profiles.active=fints' # mit echter FinTS-Anbindung
./gradlew bootRun --args='--spring.profiles.active=dev'   # Dev-Profil (H2 AUTO_SERVER=TRUE, externe Tools können die DB bei laufender App öffnen); kombinierbar: dev,fints
./gradlew build                                           # kompilieren + testen
./gradlew test                                            # alle Tests
./gradlew test --tests 'de.bankdesk.SomeTest'             # einzelne Testklasse (JUnit 5)
```

Bevor eine Aufgabe als abgeschlossen gilt, müssen alle Tests grün sein. Die TestFX-Tests (`src/test/java/de/bankdesk/ui`) öffnen echte Fenster und brauchen ein Display. Repository- und Service-Tests laufen mit `@DataJpaTest` gegen eine In-Memory-H2, deren Schema Flyway aufbaut (`src/test/resources/application.yaml`). Das H2-Passwort kommt aus der Umgebungsvariable `BANKDESK_DB_PASSWORD` (Standard `change-me`); die Datenbank liegt unter `./data/bankdesk.mv.db`.

## Architektur

Ausführlich mit Begründungen: `docs/architektur.md`.

Schichten und Pakete: `ui` (FXML + Controller) → `service` → `repo` → H2; `service` → `bank` (Interface) → `bank.fints` / `bank.mock`. Controller enthalten keine Fachlogik, sie rufen nur Services auf. Datenbankzugriff nur über die Spring-Data-Repositories in `repo/`. Services liefern der Oberfläche Lesemodelle (`AccountView`, `BookingRow`), keine Entitäten mit Beziehungen (wegen `open-in-view: false`). Die Bankschicht kennt keine JPA-Entitäten, nur Records (`SyncRequest`/`SyncResult`, `TransferOrder`/`TransferResult`).

**Startreihenfolge (JavaFX besitzt den Haupt-Thread):** `BankDeskApplication.main` ruft `Application.launch(FxApplication)` auf; `FxApplication.init()` startet den Spring-Kontext, `start()` lädt `fxml/main.fxml` mit `loader.setControllerFactory(context::getBean)`. Jeder FXML-Controller ist daher eine Spring-Bean mit Konstruktor-Injection. `main.fxml` bindet die Tabs `bankaccess.fxml` und `bookings.fxml` per `fx:include` ein; `MainController` verdrahtet sie (Konto öffnen, nach Änderungen neu laden). Die Controller des Hauptfensters sind Singleton-`@Component`s; Dialog-Controller sind `@Scope(PROTOTYPE)` und werden über `ui/DialogService` geöffnet (lädt FXML auf dieselbe Weise und zeigt fenstermodale Stages). Neuer Dialog: FXML unter `resources/fxml`, Controller mit Prototype-Scope und `init(...)`/Ergebnis-Getter, Öffner-Methode in `DialogService`.

**Bank-Abstraktion:** Bankzugriff ausschließlich über das Interface `bank/BankConnector`. Ein Aufruf = eine Bank-Sitzung mit allen Geschäftsvorfällen einer Benutzeraktion (`synchronize` bündelt Kontenliste, `SaldoReq` und `KUmsAll`), damit möglichst nur eine PIN/TAN nötig ist. `MockBankConnector` (`@Profile("!fints")`, Standard) liefert deterministische Testdaten; `FinTsBankConnector` (`@Profile("fints")`) ist die hbci4j-Implementierung.

**Bankaufrufe aus der Oberfläche:** immer über `ui/BankActions` (PIN abfragen, starten, Ergebnis melden) und `ui/BankTaskRunner`. Der Runner führt alle Bankaufrufe nacheinander in **einem** Hintergrund-Thread aus (nie zwei Sitzungen gleichzeitig auf einer Passport-Datei), stellt `running`/`status` für die Statusleiste bereit und zeigt Fehler als Dialog; `UserCancelledException` erscheint nur als „Abgebrochen.“. Services, die die Bank aufrufen (`AccountSyncService`, `TransferService`), halten während des Bankaufrufs **keine** DB-Transaktion offen (TAN kann Minuten dauern), sondern nutzen kurze `TransactionTemplate`-Abschnitte davor und danach, und überschreiben die PIN im `finally`.

**Threading-Modell von hbci4j:** hbci4j hält globalen Zustand pro `ThreadGroup`. Deshalb führt `FinTsBankConnector.inOwnThreadGroup` jede Sitzung in einem neuen Thread mit eigener ThreadGroup aus und ruft jedes Mal `HBCIUtils.init(...)` mit einem neuen `BankDeskHbciCallback` auf. Fehler werden von `toFailure` ausgepackt; dabei bleibt `UserCancelledException` erhalten, damit die UI Abbruch und Fehler unterscheiden kann.

**Callback → UI und zurück:** hbci4j fragt PIN, TAN, TAN-Verfahren usw. über `BankDeskHbciCallback.callback(...)` im Arbeits-Thread ab. PIN, BLZ und Benutzerkennung kommen aus dem Record `BankLogin`; interaktive Rückfragen laufen über das Interface `bank/BankInteraction`, implementiert von `ui/FxBankInteraction`. Dieser wechselt per `Platform.runLater` + `CompletableFuture` in den FX-Thread und blockiert, bis der Dialog zurückkehrt. Ein leeres `Optional` bedeutet Abbruch durch den Benutzer → `UserCancelledException`. photoTAN-/QR-TAN-Grafiken werden mit `MatrixCode`/`QRCode` aus hbci4j dekodiert und im `PhotoTanDialogController` angezeigt. Beim decoupled-Verfahren (`NEED_PT_DECOUPLED`) zeigt `confirmDecoupled` einen Hinweis; nach „Freigegeben“ fragt hbci4j den Status ab. Das zuletzt genutzte TAN-Verfahren wird in `BankAccess.tanMethod` gespeichert und beim nächsten Mal ohne Rückfrage genommen.

**Passports:** eine hbci4j-Passport-Datei pro Bank und Benutzer unter `data/passports/`, mit der PIN verschlüsselt (die Passphrase-Callbacks antworten mit der PIN).

## Domänenmodell

Die Entitäten heißen im Code englisch. Lombok `@Getter`/`@Setter`/`@ToString` (Beziehungen mit `@ToString.Exclude`), `equals`/`hashCode` nur über die ID – **kein `@Data`** auf Entitäten.

- `BankAccess` (Bank-Zugang): Name, BLZ, Benutzerkennung, FinTS-URL, zuletzt genutztes TAN-Verfahren.
- `Account` (Konto): gehört zu einem `BankAccess`; IBAN (eindeutig je Zugang), BIC, Bezeichnung, Kontoart, Währung, Inhaber, Saldo, Saldo-Stand, letzter Umsatzabruf.
- `BookingEntry` (Umsatz): gehört zu einem `Account`; Buchungsdatum, Valuta, Betrag, Währung, Gegenpartei (Name, IBAN), Verwendungszweck, Kategorie, Bankreferenz, `fingerprint`.
- `Transfer` (Überweisungsprotokoll): Status `ENTWURF` → `GESENDET` / `FEHLGESCHLAGEN` / `ABGEBROCHEN`.
- Wertobjekte/Helfer: IBAN-Prüfung über `de.speedbanking.iban.Iban` (iban-commons), dazu `Ibans` (Eingabe normalisieren, für die Anzeige formatieren), `Amounts` (deutsche Schreibweise lesen/anzeigen). `BookingFilter` (Service-Paket) ist der Umsatzfilter als Record/`Predicate`, angewendet über eine `FilteredList`.

**Schema:** Flyway-Migrationen unter `src/main/resources/db/migration`, Hibernate nur `ddl-auto: validate`. Schemaänderungen immer als neue Migration `V<n>__….sql`, nie bestehende ändern. V1 entspricht dem früheren Hibernate-Schema; ältere Datenbanken werden per `baseline-on-migrate` auf V1 gesetzt. Löschen eines Zugangs kaskadiert in der Datenbank (`ON DELETE CASCADE`), deshalb `BankAccessRepository.deleteWithDependentsById`.

**Duplikaterkennung:** `BookingFingerprint` = SHA-256 über Konto, Buchungstag, Valuta, Betrag, Währung, Gegenpartei, Zweck plus laufende Nummer für inhaltsgleiche Buchungen eines Tages; Unique-Constraint (Konto, Fingerprint). Damit die Nummer stabil ist, beginnt jeder Abruf am letzten bekannten Buchungstag (ganze Tage); der erste Abruf reicht 90 Tage zurück.

## Regeln

- Geldbeträge immer als `BigDecimal`, nie `double`/`float`.
- Datumswerte als `LocalDate` bzw. `LocalDateTime`.
- Netzwerk- und Bankaufrufe laufen in einem JavaFX-`Task` im Hintergrund, nie im UI-Thread. UI-Änderungen nur über den FX-Application-Thread.
- Jeder Bankaufruf zeigt Fortschritt an und meldet Fehler in einem Dialog.
- Beim erneuten Abruf von Umsätzen dürfen keine Duplikate gespeichert werden (mit Tests absichern).
- IBANs werden per Prüfsumme validiert.
- Überweisungen nur nach einer Bestätigungsansicht mit allen Daten und anschließender TAN.
- Annahmen über das Verhalten von hbci4j, die noch nicht gegen eine echte Bank geprüft sind, sind mit `UNGEPRÜFT`-Kommentaren markiert (in `FinTsBankConnector` und `BankDeskHbciCallback`); neue ungeprüfte Annahmen ebenso markieren.
- Eine Lizenz ist noch nicht gewählt; dabei ist die LGPL 2.1 von hbci4j zu beachten.
- Wir benutzen Lombok für die Getter- und Setter-Methoden. 
- Für IBAN-Funktionalität verwenden wir die Library iban-commons.


## Sicherheit

- PIN und TAN werden nie gespeichert oder geloggt – auch nicht in Exceptions. Testdaten stammen nie aus echten Konten.
- Die PIN wird als `char[]` übergeben und nach Gebrauch mit `Arrays.fill` überschrieben.
- Der `log`-Callback von hbci4j gibt nur Stufen ≤ 2 weiter, weil höhere Stufen Protokolldaten enthalten können – nicht erhöhen.
- `HAVE_VOP_RESULT` (Empfängerprüfung): Bei Abrufen immer `false`; bei Überweisungen entscheidet der Benutzer im Dialog (Vorgabe ist „Abbrechen“). Eine Namensabweichung nie automatisch bestätigen.
- Die H2-Datenbank ist (noch) nicht verschlüsselt (`CIPHER=AES`); das ist bewusst zurückgestellt.
- `data/`, `*.passport`, `*.mv.db` und `application-local.properties` stehen in `.gitignore` und dürfen nicht committet werden.

## Tests

- Unit-Tests für Services und Repositories zuerst schreiben, dann implementieren.
- UI-Tests mit TestFX: FXML mit einem von Hand gebauten Controller laden (`ui/FxTestSupport`), Services als Mockito-Mocks.
- Alle Tests laufen gegen `MockBankConnector` oder einen Mockito-Mock von `BankConnector`, nie gegen eine echte Bank.

## Arbeitsweise mit Claude

- Größere Features zuerst im Plan Mode planen, Plan freigeben lassen, dann umsetzen.
- Nach jedem Feature: Selbst-Review auf Fehler, Thread-Probleme und Verstöße gegen diese Datei.
- Neue Erkenntnisse und Konventionen hier ergänzen.
