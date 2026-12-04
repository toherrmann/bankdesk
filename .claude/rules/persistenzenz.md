## Domänenmodell

Die Entitäten heißen im Code englisch. Lombok `@Getter`/`@Setter`/`@ToString` (Beziehungen mit `@ToString.Exclude`), `equals`/`hashCode` nur über die ID – **kein `@Data`** auf Entitäten.

- `BankAccess` (Bank-Zugang): Name, BLZ, Benutzerkennung, FinTS-URL, zuletzt genutztes TAN-Verfahren.
- `Account` (Konto): gehört zu einem `BankAccess`; IBAN (eindeutig je Zugang), BIC, Bezeichnung, Kontoart, Währung, Inhaber, Saldo, Saldo-Stand, letzter Umsatzabruf, Umsatzhistorie vollständig.
- `BookingEntry` (Umsatz): gehört zu einem `Account`; Buchungsdatum, Valuta, Betrag, Währung, Gegenpartei (Name, IBAN), Verwendungszweck, Kategorie, Bankreferenz, `fingerprint`.
- `Transfer` (Überweisungsprotokoll): Status `ENTWURF` → `GESENDET` / `FEHLGESCHLAGEN` / `ABGEBROCHEN`.
- Wertobjekte/Helfer: IBAN-Prüfung über `de.speedbanking.iban.Iban` (iban-commons), dazu `Ibans` (Eingabe normalisieren, für die Anzeige formatieren), `Amounts` (deutsche Schreibweise lesen/anzeigen). `BookingFilter` (Service-Paket) ist der Umsatzfilter als Record/`Predicate`, angewendet über eine `FilteredList`.

**Schema:** Flyway-Migrationen unter `src/main/resources/db/migration`, Hibernate nur `ddl-auto: validate`. Schemaänderungen immer als neue Migration `V<n>__….sql`, nie bestehende ändern. V1 entspricht dem früheren Hibernate-Schema; ältere Datenbanken werden per `baseline-on-migrate` auf V1 gesetzt. Löschen eines Zugangs kaskadiert in der Datenbank (`ON DELETE CASCADE`), deshalb `BankAccessRepository.deleteWithDependentsById`.

**Duplikaterkennung:** `BookingFingerprint` = SHA-256 über Konto, Buchungstag, Valuta, Betrag, Währung, Gegenpartei, Zweck plus laufende Nummer für inhaltsgleiche Buchungen eines Tages; Unique-Constraint (Konto, Fingerprint). Damit die Nummer stabil ist, beginnt jeder Abruf am letzten bekannten Buchungstag (ganze Tage); der erste Abruf eines Kontos holt alle Umsätze, die die Bank liefert (FinTS: Startdatum aus dem Speicherzeitraum `timerange` der BPD, ohne Angabe kein Startdatum; älter als 90 Tage verlangt meist eine TAN). Danach ist `Account.bookingHistoryComplete` gesetzt; Konten aus der Zeit des 90-Tage-Abrufs holen die ältere Historie beim nächsten Abruf einmalig nach.
