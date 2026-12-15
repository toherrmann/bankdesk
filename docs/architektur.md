# BankDesk – Architektur

Dieses Dokument beschreibt die Architektur für die Funktionen Konten abrufen und speichern, Konten im Zugang anzeigen, Umsatzansicht mit Filter und Überweisungen.

**Stand (26.11.2026):** Abschnitte 2–7 sind umgesetzt, außer der Datenbankverschlüsselung (bewusst zurückgestellt). Abweichungen vom ursprünglichen Vorschlag stehen in Abschnitt 9. Abschnitt 1 beschreibt den Zustand **vor** dem Umbau.

## 1. Ausgangslage (vor dem Umbau)

- **Hauptfenster (`BankAccessController`)** ruft die Repositories direkt auf, baut den `BankLogin`, startet einen `Task` in einem eigenen Thread und zeigt Fehler an. Es gibt keine Service-Schicht. `testRunning` verhindert Doppelklicks nur für diese eine Aktion, nicht parallele Bankaufrufe insgesamt.
- **Löschen eines Zugangs** lässt die Passport-Datei unter `data/passports/` liegen; Konten und Umsätze hängen nicht am Zugang.
- **Bearbeiten-Dialog (`EditDialogController`)** enthält die Eingabeprüfung und ändert direkt das Objekt aus der Tabelle. Scheitert das Speichern, zeigt die Tabelle trotzdem die neuen Werte.
- **Domäne:** `BankAccess.pin` wird als Spalte angelegt, obwohl nie befüllt. `hbciVersion` und `tanMethod` werden nicht genutzt (HBCI-Version fest `HBCI_300`). `Account` gehört zu keinem Zugang und hat keinen Saldo. `BookingEntry` hat keine Valuta und kein Merkmal zur Duplikaterkennung. Alle Entitäten nutzen Lombok `@Data` – mit Beziehungen führt das zu Endlosschleifen in `equals`/`hashCode`/`toString` und ungewolltem Nachladen.
- **Bankanbindung:** Die Trennung `BankConnector` / `TanPrompter` / `FxTanPrompter` ist gut und bleibt. Aber:
  - `fetchBookings` gibt die JPA-Entität `BookingEntry` zurück, die Bankschicht hängt damit an der Persistenz.
  - `fetchBookings` setzt weder Host noch Port und setzt eine Passport-Datei aus einem früheren Verbindungstest voraus.
  - Jede Methode öffnet eine eigene Sitzung mit eigener PIN- und ggf. TAN-Abfrage.
  - `HAVE_VOP_RESULT` wird fest mit `false` beantwortet. Für Abrufe richtig; bei Überweisungen würde so jede Namensabweichung zum Abbruch führen, ohne dass der Benutzer entscheiden kann.

## 2. Schichten und Pakete

```
de.bankdesk
 ├─ ui                 Controller, Dialoge, BankTaskRunner (Hintergrund-Tasks, Fortschritt, Fehlerdialog)
 ├─ service            Fachlogik und Transaktionen: BankAccessService, AccountSyncService,
 │                     BookingQueryService, TransferService
 ├─ domain             Entitäten und Wertobjekte (Iban, Money), Fachregeln
 ├─ repo               Spring Data (+ Specifications für den Umsatzfilter)
 └─ bank               Schnittstelle zur Bank: BankConnector, BankInteraction, DTO-Records
     ├─ fints          hbci4j-Implementierung
     └─ mock           MockBankConnector (Profil "mock", Standard in Entwicklung und Tests)
```

Abhängigkeiten zeigen nur nach unten: `ui → service → repo/domain` und `service → bank`. Die Bankschicht kennt keine JPA-Entitäten. Controller enthalten keine Fachlogik.

## 3. Domänenmodell

| Entität | Felder | Beziehung |
|---|---|---|
| `BankAccess` | Name, BLZ, Benutzerkennung, FinTS-URL, bevorzugtes TAN-Verfahren | 1:n `Account`, Löschen kaskadiert |
| `Account` | IBAN (eindeutig je Zugang), BIC, Bezeichnung, Kontoart, Währung, Saldo, Saldo-Stand, letzter Umsatzabruf | n:1 `BankAccess`, 1:n `BookingEntry` |
| `BookingEntry` | Buchungsdatum, Valuta, Betrag, Währung, Gegenpartei (Name/IBAN), Verwendungszweck, Kategorie, `fingerprint` | n:1 `Account` |
| `Transfer` (Protokoll) | Auftraggeberkonto, Empfänger, IBAN, Betrag, Zweck, Status (`ENTWURF`, `GESENDET`, `FEHLGESCHLAGEN`), Zeitstempel | n:1 `Account` |
| `SavedFilter` (später) | Name + Filterkriterien | – |

- **IBAN:** Prüfung (Länge je Land, Prüfziffer Modulo 97) und Aufbau deutscher IBANs über die Library iban-commons (`de.speedbanking.iban.Iban`, Apache 2.0). `domain/Ibans` normalisiert Eingaben (Leerzeichen, Kleinbuchstaben) und formatiert für die Anzeige, weil die Library in der Standard-Konfiguration nur normalisierte IBANs annimmt.
- **Beträge:** `BigDecimal` mit Skala 2; das Vorzeichen bestimmt Ein- oder Ausgang.
- **Umsatzfilter (`service/BookingFilter`):** Record mit Zeitraum, Betrag von/bis (ohne Vorzeichen verglichen), Suchtext (Gegenpartei/Verwendungszweck) und Richtung; implementiert `Predicate<BookingRow>` und wird in der Oberfläche über eine `FilteredList` angewendet. Später als `SavedFilter` speicherbar.
- **Lombok:** `@Getter`/`@Setter` statt `@Data`; `equals`/`hashCode` nur über die ID; `toString` ohne Beziehungen.

## 4. Speicherung

- **Flyway statt `ddl-auto: update`**, sobald die Beziehungen kommen. `ddl-auto` dann nur noch `validate`.
- **Test- und Produktionsdatenbank:** Mit der Mock-Bank (ohne Profil `fints`) läuft BankDesk im Testmodus auf `data/bankdesk-test`, mit Profil `fints` auf `data/bankdesk`, damit sich Testdaten und echte Bankdaten nie mischen. `DatabaseMode.asDatabaseName()` setzt beim Start `bankdesk.db.name` nach den von Spring aufgelösten Profilen; der Masterpasswort-Dialog läuft vor Spring und erkennt den Modus mit `DatabaseMode.detect` aus Kommandozeile, Systemproperty und `SPRING_PROFILES_ACTIVE`. Im Testmodus steht das im Fenstertitel. Jede Datenbank hat ihr eigenes Masterpasswort.
- **Masterpasswort:** Das H2-Passwort kommt aus `BANKDESK_DB_PASSWORD`. Fehlt die Variable, fragt `FxApplication` beim Start einen Dialog ab (`master-password-dialog.fxml`), bevor Spring startet: „eingeben“ bei vorhandener Datenbankdatei des Modus (`data/bankdesk-test.mv.db` bzw. `data/bankdesk.mv.db`, siehe Testmodus), sonst „festlegen“ mit Wiederholung (mind. 8 Zeichen). Spring startet dann im Hintergrund; das Passwort wird per `MasterPassword.asDatasourcePassword` mit höchster Priorität als `spring.datasource.password` gesetzt. Ein falsches Passwort (SQLState 28000 in der Ursachenkette) hält den Dialog offen. Ein Passwortwechsel ist noch nicht vorgesehen.
- **Verschlüsselung (`CIPHER=AES`):** zurückgestellt. Empfehlung bleibt, sie vor dem ersten echten Datenabruf einzuschalten; eine bestehende unverschlüsselte Datenbank lässt sich nur durch Export und Neuanlage umstellen.
- **Duplikaterkennung:** FinTS liefert nicht in jeder Antwort eine stabile Buchungs-ID. Deshalb ein `fingerprint`: Hash aus Konto, Buchungsdatum, Valuta, Betrag, Gegenpartei-IBAN und Verwendungszweck, plus laufender Zähler für identische Buchungen am selben Tag. Unique-Constraint auf (Konto, Fingerprint); beim Abruf wird nur Neues eingefügt. Mit Tests absichern (Doppelabruf über den Mock).
  - Vorgemerkte Umsätze (`getFlatDataUnbooked()`, MT942-Teil der Antwort auf `KUmsAll`) werden nicht gespeichert, weil sie sich bis zur Buchung noch ändern und keinen stabilen Schlüssel haben. Sie kommen als `AccountData.pendingBookings` mit und liegen nur im Speicher (`PendingBookingService`, je Konto); jeder Umsatzabruf ersetzt sie, nach einem Neustart fehlen sie bis zum nächsten Abruf. Die Umsatztabelle zeigt sie oben, kursiv und gedämpft (`booking-pending`), ohne Sachkonto; die Summenzeile weist sie getrennt aus. Gebucht kommen sie regulär über `getFlatData()`.
  - Der erste Abruf eines Kontos holt die gesamte Historie (Startdatum aus dem Speicherzeitraum der BPD, ohne Angabe keins), danach ab dem letzten Buchungstag. Hat die Bank beim ersten Abruf weniger geliefert, holt „Gesamte Umsatzhistorie neu abrufen …“ (Kontextmenü im Bereich „Konten“, `AccountSyncService.requestFullHistory`) sie erneut; vorhandene Umsätze und Sachkonten bleiben. Zur Diagnose loggt `FinTsBankConnector` je Konto Speicherzeitraum laut BPD, Startdatum, Zeitraum der gelieferten Umsätze und die Hinweise der Bank (3xxx).
  - hbci4j liefert bei CAMT-Abrufen `UmsLine.id`; sie wird als `bankReference` gespeichert, aber nicht zur Duplikaterkennung genutzt (UNGEPRÜFT: ob sie stabil ist, und MT940-Abrufe haben sie nicht).
- **Umsätze aus CSV-Dateien** (`BookingImportService`, `BookingCsvReader`): für ältere Umsätze, die die Bank per FinTS nicht mehr liefert (Commerzbank: 90 Tage), aus dem Export des Online-Bankings. Jeder Umsatz hat eine Quelle (`BookingEntry.source`: `BANK` | `IMPORT`, Migration V5). Regel **„ein Tag – eine Quelle“**: Der Import übernimmt nur Tage vor heute, an denen das Konto noch keinen Umsatz hat (auch Lücken zwischen vorhandenen Tagen); ein Bankabruf überspringt Tage mit importierten Umsätzen (`AccountSyncService.storeBookings`). Bank und Export bereiten Gegenpartei und Verwendungszweck verschieden auf, deshalb würde der Fingerprint dieselbe Buchung aus beiden Quellen nicht als gleich erkennen. Den Fingerprint bekommen importierte Umsätze trotzdem (ganze Tage aus einer Datei, laufende Nummer stabil), damit ein erneuter Import nichts doppelt. Der laufende Tag wird nicht importiert, weil ein Export ihn unvollständig enthalten kann.
- **Import-Filter** (`service/filter`): erweiterbare Kette, die neue Umsätze vor dem Speichern aufbereitet. Jeder Filter implementiert `ImportFilter` und ist eine Spring-Bean (`@Component`, Reihenfolge per `@Order`); `ImportFilterChain` sammelt alle ein. Sie läuft in `AccountSyncService.storeBookings` (Anlass `BANK`) und `BookingImportService.importBookings` (`IMPORT`) nach dem Fingerprint und vor `saveAll`, nachträglich über `LedgerRuleService.applyToExisting` (`REAPPLY`, Umsätze ohne Sachkonto). Filter sehen Umsätze nur als `FilterableBooking`: alles lesbar, schreibbar nur freigegebene Felder (derzeit das Sachkonto), damit Fingerprint und Duplikaterkennung stabil bleiben. Scheitert ein Filter, wird das geloggt und die übrigen laufen weiter. Erster Filter ist `LedgerRuleFilter` („Sachkonten-Regeln“, Entität `LedgerRule`, Migration V6): Feld (Gegenpartei, IBAN, Zweck oder beides), Vergleich (enthält, beginnt mit, ist gleich, regulärer Ausdruck; ohne Groß-/Kleinschreibung, Leerraum zählt als ein Leerzeichen), Richtung (alle, Eingänge, Ausgänge) und Sachkonto. Regeln gelten für alle Konten oder nur für ein Bankkonto; kontobezogene gehen vor, sonst gilt die Position, die erste passende gewinnt. Vorhandene Sachkonten (von Hand oder aus der CSV-Spalte) werden nie überschrieben. Zweiter Filter ist `PurposeCleanupFilter` („Verwendungszweck aufbereiten“, `@Order(10)`, vor den Regeln; Migration V7): `SepaPurpose` zerlegt den strukturierten SEPA-Verwendungszweck (`SVWZ+` Text, `EREF+` Ende-zu-Ende-Referenz, `KREF+` Kundenreferenz, `MREF+` Mandatsreferenz, `CRED+` Gläubiger-ID, `ABWA+`/`ABWE+` abweichender Auftraggeber/Empfänger; `NOTPROVIDED` gilt als leer) in `BookingEntry.displayPurpose` und eigene Felder. Das Original `purpose` bleibt wegen des Fingerprints unverändert; Sachkonten-Regeln prüfen Original und aufbereiteten Text. Für neue MT940-Umsätze liefert `FinTsBankConnector` die Originalzeilen (`BookingData.purposeLines`, gespeichert in `purposeLines`); `SepaPurpose.joinLines` hängt volle 27-Zeichen-Zeilen ohne Leerzeichen an, damit keine Wörter zerrissen werden (UNGEPRÜFT gegen echte Bank). Vorhandene Umsätze haben nur den mit Leerzeichen verbundenen Text. `ImportFilter.apply` liefert die Anzahl geänderter Umsätze; `ImportFilterService.applyToExisting` wendet alle Filter auf alle gespeicherten Umsätze an (Button „Filter anwenden“ im Bereich „Regeln“, Rückmeldung je Filter). Vormerkungen laufen nicht durch die Filter, `BookingRow.pending` bereitet ihren Zweck direkt auf.
- **Lesemodelle:** Wegen `open-in-view: false` liefern Services an die Oberfläche Records (z. B. `AccountView`, `BookingRow`) statt Entitäten. Das vermeidet `LazyInitializationException` im FX-Thread.

## 5. Bankanbindung

### Sitzung pro Benutzeraktion

Statt einer Sitzung pro Methode bündelt eine Sitzung alle Geschäftsvorfälle einer Benutzeraktion:

```java
SyncResult synchronize(BankLogin login, BankEndpoint endpoint, SyncRequest request);
// SyncRequest: Konten? Salden? Umsätze ab Datum für IBANs X, Y?
TransferResult transfer(BankLogin login, BankEndpoint endpoint, TransferOrder order);
```

- Innen werden mehrere Geschäftsvorfälle in die Warteschlange gelegt: Kontoliste aus dem Passport, `SaldoReq`, `KUmsAll`, `UebSEPA` (UNGEPRÜFT: genaue Namen und Parameter in hbci4j 4.1.8).
- Pro Klick auf „Aktualisieren“ gibt es so eine PIN-Abfrage und möglichst nur eine TAN.
- Rückgabe sind DTO-Records. Den Abgleich mit der Datenbank übernimmt `AccountSyncService`.
- `BankEndpoint` (Host, Port, HBCI-Version) wird bei jedem Aufruf mitgegeben.
- `testConnection` wird ein Sonderfall von `synchronize` (nur Kontenliste).

### `TanPrompter` → `BankInteraction`

Zu Auswahl, TAN und photoTAN/QR-TAN kommen:

- `confirmPayee(PayeeCheck)` für die Empfängerprüfung. `HAVE_VOP_RESULT` wird nur bei Abrufen fest mit `false` beantwortet; bei Überweisungen zeigt der Callback das Ergebnis an und der Benutzer entscheidet (Vorgabe „Abbrechen“).
- `confirmDecoupled(String)`: Hinweis „Bitte in der App freigeben“ für das decoupled-Verfahren.

Laut hbci4j-Quellen (4.1.8) fügt der Passport den VoP-Schritt selbst ein; `GVVoP` legt das Ergebnis als `GVRVoP.VoPResult` unter `KEY_VOP_RESULT` im Passport ab und löst den Callback nur aus, wenn mindestens ein Eintrag nicht `MATCH` ist. UNGEPRÜFT gegen eine echte Bank.

### Ausführung im Hintergrund

`ui/BankTaskRunner` führt **alle Bankaufrufe nacheinander** in einem einzigen Hintergrund-Thread aus, damit nie zwei Sitzungen gleichzeitig auf dieselbe Passport-Datei schreiben. Er übernimmt außerdem Fortschrittsdialog, Fehlermeldung und die Sonderbehandlung von `UserCancelledException`. Damit ist die Regel „Fortschritt und Fehlerdialog bei jedem Bankaufruf“ an einer Stelle gelöst. Den Fortschritt zeigt die Statusleiste des Hauptfensters; dort erscheinen auch die Ergebnismeldungen über `ui/StatusInfo` und blenden nach einigen Sekunden aus (Mechanismus aus faktura). Fehler bleiben Dialoge, damit sie nicht übersehen werden. `ui/BankActions` bündelt die Abläufe „gespeicherte PIN nehmen (sonst abfragen) → Aufruf starten → Ergebnis melden“ für beide Bereiche. Die PIN liegt im Schlüsselbund des Systems (`service/PinService` → `service/PinStore`, Implementierung `KeyringPinStore` mit java-keyring), weil die H2-Datenbank nicht verschlüsselt ist. Fehlt sie oder lehnt die Bank sie ab, erscheint der PIN-Dialog, und der Aufruf startet mit der eingegebenen PIN neu; eine abgelehnte PIN wird nie automatisch erneut gesendet. Das `onFinished` eines Aufrufs läuft genau einmal am endgültigen Ende (Erfolg, Fehler, Abbruch, auch im PIN-Dialog), nie schon vor der PIN-Abfrage; darauf baut der **Kontenrundruf** (`BankActions.synchronizeAll`, Button in den Bereichen „Konten“ und „Umsätze“) auf: Er ruft die Zugänge nacheinander mit Umsätzen ab, startet den nächsten erst im `onFinished` des vorigen, lässt sich von Fehlern oder Abbrüchen einzelner Zugänge nicht aufhalten und zeigt am Ende eine Zusammenfassung als Dialog (`DialogService.showRoundCall`, `RoundCallDialogController`): eine Tabellenzeile je Konto (Saldo, neue Umsätze, Vormerkungen) aus `SyncSummary.accountResults`, fehlgeschlagene oder abgebrochene Zugänge als rote Zeile, darunter Fehlermeldungen und Hinweise der Banken. Fehler einzelner Zugänge erscheinen dabei nicht als eigener Dialog (`runWithPin` mit `collectErrors`), damit der Rundruf nicht nach jedem Zugang auf einen Klick wartet; sie stehen in der Zusammenfassung und mit Stacktrace im Log. Die Passport-Datei ist mit der PIN verschlüsselt. Lehnt die Bank die Anmeldung ab, solange der Passport noch keine System-ID hat (neu angelegt oder nach „Lokale Daten zurücksetzen“), löscht `FinTsBankConnector` die Datei: Sie ist mit der abgelehnten PIN verschlüsselt, eine neu eingegebene PIN könnte sie nie öffnen (beobachtet bei der DKB, Bug 6), und ohne System-ID enthält sie nichts, was nicht neu geholt wird. Passports mit System-ID bleiben; dort meldet `loadPassport` eine nicht passende PIN lokal, ohne Fehlversuch bei der Bank.

### Mock und echte Anbindung

- `MockBankConnector` unter Profil `mock` (Standard): feste Testkonten und Umsätze, Doppelabruf zum Testen der Duplikaterkennung, simulierte TAN- und Empfängerprüfung. Alle Tests laufen dagegen.
- `FinTsBankConnector` nur unter Profil `fints`. Die Produktregistrierung (`bankdesk.fints.product-id`) liegt lokal in `application-local.properties`, das `application.yaml` per `spring.config.import` optional einliest.

## 6. Oberfläche

Hauptfenster (`main.fxml`) im Stil von faktura: blaue Kopfzeile mit Navigation (fünf Bereiche, der aktive orange), darunter je Bereich eine blaue Filterleiste, unten Aktionsleiste mit orangen Buttons und blaue Statusleiste:

- **Bereich „Bank-Zugänge“:** links die Zugänge, rechts deren Stammdaten; Pflege über den Bearbeiten-Dialog. Dieser schlägt zur BLZ (oder einer eingefügten deutschen IBAN) Name und FinTS-URL aus der Bankliste `blz.properties` von hbci4j vor (`service/BankDirectory`, direkt aus dem Jar gelesen, ohne `HBCIUtils.init`); eigene Eingaben werden nicht überschrieben. Doppelklick auf einen Zugang wechselt in den Bereich „Konten“ mit diesem Zugang als Filter.
- **Bereich „Konten“** (`accounts.fxml`, `AccountsController`): unten Aktionen („Salden aktualisieren“, „Umsätze abrufen“, „Umsätze anzeigen“, „Überweisung …“), oben in der Filterleiste eine Selectbox „Bank-Zugang“; „Alle Bank-Zugänge“ zeigt die Konten aller Zugänge mit zusätzlicher Spalte „Bank-Zugang“. Beim Wechsel in den Bereich über die Navigation steht der Filter auf „Alle Bank-Zugänge“; der Doppelklick auf einen Zugang filtert auf diesen. Kontentabelle: Bezeichnung, IBAN, Saldo (rechtsbündig, negativ rot), Stand, Kontenplan (Auswahl per Doppelklick in der Zelle; dort öffnet der Doppelklick nicht die Umsätze). Abrufe gelten dem gefilterten Zugang, ohne Filter dem Zugang des markierten Kontos (sonst gesperrt). Doppelklick auf ein Konto oder „Umsätze anzeigen“ öffnet den Bereich „Umsätze“.
- **Bereich „Umsätze“:** oben die Filterleiste, links ein Baum Zugang → Konten, rechts Kontodaten, Tabelle und Summenzeile (Anzahl, Eingänge, Ausgänge, Summe der gefilterten Umsätze); erreichbar per Doppelklick auf ein Konto oder „Umsätze anzeigen“. In der Spalte „Konto“ (für vier Ziffern bemessen) wird je Umsatz ein Sachkonto eingegeben; die „Kontobezeichnung“ kommt aus dem Kontenplan des Bankkontos und erscheint schon während der Eingabe (`LedgerAccountService.ledgerAccountName`; ohne Plan keine, wie nach dem Speichern). Die Spalte „Verwendungszweck“ zeigt den aufbereiteten Text (ohne SEPA-Kürzel); die Suche im Filter prüft Original und aufbereiteten Text. Doppelklick auf einen Umsatz öffnet den Detaildialog (`booking-details-dialog.fxml`, nur Anzeige: Bankkonto, Buchungstag, Valuta, Betrag, Gegenpartei mit IBAN, Verwendungszweck (aufbereitet), darunter nur gefüllte SEPA-Angaben und der Originaltext, Kategorie, Bankreferenz, Sachkonto); in der Spalte „Konto“ startet der Doppelklick stattdessen die Eingabe.
- **Umsatz-Import** im Bereich „Umsätze“: Button „Importieren …“ (`FileChooser`, aktiv mit gewähltem Konto und ohne laufenden Bankaufruf) oder Drag & Drop einer `.csv`-Datei auf die Umsatztabelle; beide rufen `BookingsController.importFile(Path)`. Der Dialog `booking-import-dialog.fxml` (`BookingImportDialogController`) zeigt die von `BookingCsvReader.detect` erkannten Einstellungen (Trennzeichen `;` `,` Tab; Zeile der Kopfzeile, auch nach Vorspann-Zeilen; Datum `TT.MM.JJJJ`, `TT.MM.JJ` oder `JJJJ-MM-TT`; Dezimalzeichen) und je Feld (`BookingCsvField`) eine Auswahl der Spalte, vorbelegt über bekannte Spaltennamen. Jede Änderung liest die Datei im Speicher neu; Vorschau mit Status je Umsatz (neu / Tag schon vorhanden / heute oder später) oder Fehlerliste mit Zeilennummern – mit Fehlern oder ohne neue Umsätze ist „Importieren“ gesperrt. Pflicht sind Buchungstag und Betrag (oder Soll und Haben). Zeilen ohne Buchungstag und Betrag sowie Fußzeilen (Text ohne Ziffern statt Datum oder kürzere Zeile ohne Datum, z. B. „Kontostand“) werden ignoriert. Eine Spalte „IBAN des eigenen Kontos“, die vom Zielkonto abweicht, ist ein Fehler. **Standardformat:** `Buchungstag;Valuta;Betrag;Währung;Empfänger/Auftraggeber;IBAN;Verwendungszweck;Kategorie;Sachkonto`, Datum `TT.MM.JJJJ`, Betrag deutsch; wird ohne Zuordnung erkannt. Lesen und Speichern laufen im FX-Thread (lokale Datei, kein Bankaufruf). Der Detaildialog eines Umsatzes zeigt die Quelle.
- **Bereich „Kontenpläne“** (`chartsofaccounts.fxml`, `ChartsOfAccountsController`): links die Kontenpläne mit Anzahl Sachkonten, rechts die Sachkonten des gewählten Plans. Anlegen und Bearbeiten über die Dialoge `chart-dialog.fxml` und `ledger-account-dialog.fxml`, die selbst über `ChartOfAccountsService` speichern und Validierungsfehler im Dialog zeigen. Änderungen laden die Bereiche „Konten“ und „Umsätze“ neu. **CSV-Import** per Button „Importieren …“ (`FileChooser`) oder Drag & Drop einer `.csv`-Datei auf den Bereich (Hervorhebung per CSS-Klasse `drop-target`); beide Wege rufen `importFile(Path)`. `ChartOfAccountsCsv` liest die Datei mit Apache Commons CSV (Kopfzeile „Kontonummer;Kontobezeichnung“, Semikolon, Texte in Anführungszeichen, Kontonummer genau 4 Ziffern, keine doppelten Nummern; UTF-8 mit oder ohne BOM, sonst Windows-1252) und sammelt Fehler mit Dateizeile. Der Import-Dialog (`chart-import-dialog.fxml`) zeigt Vorschau oder Fehlerliste – mit Fehlern wird nichts importiert – und importiert in einen neuen Plan (Name aus dem Dateinamen vorgeschlagen) oder einen vorhandenen. `ChartOfAccountsService.importLedgerAccounts` speichert in einer Transaktion; vorhandene Nummern bekommen die Bezeichnung aus der Datei, andere Sachkonten bleiben.
- **Bereich „Regeln“** (`rules.fxml`, `RulesController`): Sachkonten-Regeln des Import-Filters als Tabelle (Position, Name, Gilt für, Bedingung, Richtung, Sachkonto, aktiv); anlegen und bearbeiten im Dialog `rule-dialog.fxml` (`RuleDialogController`, speichert selbst über `LedgerRuleService`; das Sachkontofeld ist für vier Ziffern bemessen und zeigt schon während der Eingabe die Bezeichnung: aus dem Kontenplan des gewählten Bankkontos, bei Regeln für alle Konten aus allen Plänen mit Planname), „Nach oben/unten“ ändert die Reihenfolge. „Filter anwenden“ wendet alle Import-Filter auf die vorhandenen Umsätze an (Sachkonten nur für Umsätze ohne Sachkonto; nur Datenbank, im FX-Thread wie die übrigen Speicheraktionen), meldet die Anzahl je Filter in der Statusleiste und lädt die Umsätze neu.
- **Überweisung:** Dialog in drei Schritten: Eingabe (Auftraggeberkonto, Empfänger, IBAN mit Prüfung beim Tippen, BIC optional, Betrag, Verwendungszweck, Termin optional) → Bestätigungsansicht mit allen Daten → PIN, Empfängerprüfung und TAN über `BankInteraction`. Der Ausgang wird im `Transfer`-Protokoll festgehalten. Geprüft werden: Pflichtfelder, IBAN-Prüfziffer, BIC-Format, Betrag > 0 mit max. 2 Nachkommastellen, Längen (Name 70, Zweck 140), SEPA-Zeichensatz (DK), Termin in der Zukunft. Option **Echtzeitüberweisung** (Checkbox, Vorgabe aus; nur ohne Termin, beide schließen sich im Dialog aus): `TransferOrder.instant` → hbci4j-Job `InstUebSEPA` (HKIPZ, gleiche Parameter wie `UebSEPA`); meldet die Bank im Ergebnis einen Ablehnungsgrund (`GVRInstUebSEPA.cancellationCode`), gilt die Überweisung als fehlgeschlagen. Die Bestätigungsansicht zeigt „Echtzeit – sofort und unwiderruflich“; `Transfer.instant` steht im Protokoll.

## 7. Umbauten vor den neuen Funktionen

In dieser Reihenfolge, jeder Schritt einzeln testbar:

1. **Domäne bereinigen:** `BankAccess.pin` entfernen; `hbciVersion` entfernen oder nutzen; `@Data` ersetzen (siehe Abschnitt 3); Beziehung `Account` → `BankAccess` anlegen.
2. **Test-Grundlage:** `MockBankConnector` und Profile; `@DataJpaTest` für Repositories; TestFX als Abhängigkeit.
3. **Service-Schicht:** `BankAccessService` übernimmt Speichern, Löschen (inklusive Passport-Datei und Kaskade) und die Eingabeprüfung aus `EditDialogController`. Der Dialog liefert ein Formular-Record, statt die Entität aus der Tabelle zu ändern.
4. **`BankTaskRunner`** aus `runConnectionTest` herauslösen.
5. **`BankConnector` umbauen:** DTO-Records, `BankEndpoint` bei jedem Aufruf, Sitzungen mit mehreren Geschäftsvorfällen.
6. **Speicherung vorbereiten:** Flyway und Datenbankverschlüsselung, solange nur Testdaten vorhanden sind.

Danach folgen die geplanten Features auf dieser Grundlage.

## 8. Offene Fragen

- Ist `UmsLine.id` (CAMT) bei echten Banken stabil? Falls ja, könnte sie den Fingerprint ergänzen.
- Empfängerprüfung und Terminüberweisung (`TermUebSEPA`) sind nur gegen die hbci4j-Quellen geprüft, nicht gegen eine echte Bank.
- Konten ohne IBAN (Kreditkarten) speichert BankDesk mit der Kontonummer der Bank (`Account.accountNumber`, bei Kreditkarten die volle Kartennummer, in Logs nur gekürzt) und erkennt sie darüber wieder; Schlüssel in `SyncRequest.sinceFor` und im Fingerprint ist `Account.identifier()` (IBAN, sonst Kontonummer). Den FinTS-Abruf der Karten (HKKKS/HKKKU) rüstet BankDesk nach; bis dahin und für andere Konten ohne IBAN (Depot) überspringt ihn der Abruf, ebenso Konten, für die die Bank laut UPD (`Konto.allowedGVs`) weder Saldo- (HKSAL) noch Umsatzabruf (HKKAZ) erlaubt (z. B. das flatex-Depot mit IBAN). Ist nur eins erlaubt, wird nur das abgerufen. Die laut UPD freigeschalteten Geschäftsvorfälle speichert jeder Abruf je Konto (`SyncResult.AccountData.allowedJobs` → `Account.allowedJobs`, Codes in `bank/BankJobs`); `AccountView.allows(code)` sagt der Oberfläche, was sie anbieten darf (unbekannt = erlaubt, die Bank entscheidet). Der Überweisungsdialog sperrt Konten ohne HKCCS (z. B. flatex) und zeigt die Echtzeit-Option nur bei HKIPZ.
- Commerzbank (photoTAN) verlangt bei jeder Sitzung eine TAN schon beim Dialogaufbau. Bei Überweisungen mit Empfängerprüfung fragte hbci4j 4.1.8 zusätzlich eine überflüssige TAN ab (veraltete Challenge der Prüfanfrage beim erneuten Einreichen mit HKVPA); `BankDeskHbciCallback.dropStaleChallenge` verwirft sie, sodass zwei Abfragen bleiben (Dialogaufbau, Auftrag). Jede TAN-Abfrage steht mit Nachricht und Auftragscodes im Log (geprüft 07.12.2026: zwei Abfragen, Überweisung ausgeführt).
- Commerzbank liefert per FinTS nur die letzten 90 Tage Umsätze, obwohl die BPD 180 Tage angeben und ältere vorhanden sind (MT940 und CAMT gleich; ein Umsatzabruf mit TAN wird mit 9370 abgelehnt, geprüft 06.12.2026). Ältere Umsätze lassen sich per CSV-Import aus dem Export des Online-Bankings ergänzen (siehe Speicherung).

## 9. Abweichungen vom ursprünglichen Vorschlag

- **Filter:** in der Oberfläche über `FilteredList` statt JPA-`Specification` (Datenmenge eines privaten Kontos ist klein; so filtert die Tabelle sofort beim Tippen). Der Filter heißt im Code `BookingFilter`.
- **Protokollstatus:** zusätzlich `ABGEBROCHEN` (PIN, Empfängerprüfung oder TAN abgebrochen).
- **`BankActions`:** neue UI-Komponente für die von beiden Bereichen genutzten Abläufe.
- **Profile:** Mock-Bank ist aktiv, solange das Profil `fints` nicht gesetzt ist.
