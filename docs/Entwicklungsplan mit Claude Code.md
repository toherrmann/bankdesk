# Online-Banking-App: Entwicklungsplan mit Claude Code

Nov 26, 2026 · @Torsten

Bau die App Feature für Feature. Jedes Feature wird einmal komplett fertig: Datenmodell, Banking-Schnittstelle, Speicherung, Oberfläche und Tests. Erst dann kommt das nächste. Claude Code arbeitet am besten mit kleinen, klar umrissenen Aufträgen, einem gut dokumentierten Projekt und Tests, mit denen es seine eigene Arbeit prüfen kann.

## Phase 0: Das Fundament

Diese Phase ist wichtiger als jedes einzelne Feature.

### 1. Git einrichten

Falls noch nicht geschehen: Repository anlegen und nach jedem funktionierenden Schritt committen. Dann lässt sich jeder Fehlversuch von Claude mit einem Befehl rückgängig machen.

### 2. `/init` ausführen und CLAUDE.md ergänzen

Claude Code analysiert das Projekt und legt eine `CLAUDE.md` an. Diese Datei liest Claude in jeder Sitzung, sie ist also das wichtigste Steuerungsinstrument. Von Hand ergänzen:

- Build- und Testbefehle (z. B. `mvn clean test`, `mvn javafx:run`)
- Architekturregeln, z. B. „UI nur über FXML und Controller, keine Logik in Controllern, Bankzugriff nur über das Interface `BankingService`“
- Konventionen: Paketstruktur, Benennung, Sprache im Code und in der Oberfläche
- Sicherheitsregeln: „PIN wird nie im Klartext gespeichert oder geloggt“, „Geldbeträge immer als `BigDecimal`, nie als `double`“

### 3. Architektur prüfen lassen, bevor neuer Code entsteht

In den Plan Mode wechseln (Shift+Tab). Dort analysiert und plant Claude nur und ändert nichts. Beispiel-Prompt:

> Analysiere die bestehende Struktur, besonders den Dialog für Bankzugänge. Ich will noch folgende Funktionen bauen: Konten abrufen und speichern, Konten im Zugangs-Dialog anzeigen, Umsatzansicht mit Filter, Überweisungen. Schlag eine Architektur vor (Schichten, Domänenmodell, Speicherung, Anbindung der Bank) und sag mir, was am Bestehenden vorher umgebaut werden sollte. Noch nichts implementieren.

### 4. Drei Grundentscheidungen treffen

- **Bankanbindung:** Für deutsche Banken in der Regel FinTS/HBCI; in Java ist die übliche Bibliothek *hbci4java*. Für den Produktivbetrieb ist eine FinTS-Produktregistrierung bei der Deutschen Kreditwirtschaft nötig. Claude ein Interface `BankingService` bauen lassen, mit einer **Mock-Implementierung** (Testdaten) und einer echten FinTS-Implementierung. Die ganze Oberfläche gegen den Mock entwickeln, die echte Bank erst ganz zum Schluss anbinden.
- **Speicherung:** H2 ist bereits implementiert; Zugriff über eine Repository-Schicht. Weil es um Finanzdaten geht, die H2-Datei verschlüsselt anlegen (CIPHER=AES in der JDBC-URL), falls noch nicht geschehen.
- **Domänenmodell:** `Bankzugang` (Bank, BLZ, Benutzerkennung) → `Konto` (IBAN, Bezeichnung, Saldo, Stand) → `Umsatz` (Datum, Valuta, Betrag, Gegenpartei, Verwendungszweck, Kategorie).

Das Ergebnis von Claude als `docs/architektur.md` ablegen lassen und in der `CLAUDE.md` darauf verweisen.

## Der Ablauf für jedes Feature

Diese Schleife für jedes Feature wiederholen:

1. **Neue Sitzung starten** mit `/clear`, damit Claude keinen alten Kontext mitschleppt.
2. **Planen im Plan Mode:** Feature beschreiben, Plan lesen, nachschärfen, freigeben.
3. **Zuerst die Tests:** „Schreib zuerst Unit-Tests für Service und Repository, dann die Implementierung, und lass `mvn test` laufen, bis alles grün ist.“ Für die Oberfläche eignet sich TestFX.
4. **Selbst ausprobieren:** App starten und klicken. Was nicht passt, konkret zurückgeben, z. B. „Saldo rechtsbündig, negative Beträge rot“.
5. **Review:** „Prüf deine Änderungen kritisch auf Fehler, Thread-Probleme (UI-Thread!) und Verstöße gegen die CLAUDE.md.“ Alternativ einen Subagenten reviewen lassen, der den Code nicht selbst geschrieben hat.
6. **Committen** und neue Erkenntnisse in die `CLAUDE.md` übernehmen.

## Die Features in sinnvoller Reihenfolge

### Feature 1: Konten abrufen und speichern

> Implementiere den Abruf der Konten eines Bankzugangs über `BankingService` (vorerst die Mock-Implementierung) und speichere sie über ein `KontoRepository`. Baue einen Dialog, der für einen gewählten Zugang die Konten abruft, anzeigt und speichern lässt. Der Abruf läuft in einem JavaFX-`Task` im Hintergrund, mit Fortschrittsanzeige und Fehlerdialog.

### Feature 2: Zugangs-Dialog um Konten erweitern

> Erweitere den Dialog für Bankzugänge: Zu jedem Zugang sollen die Konten mit Bezeichnung und Saldo erscheinen (TreeView oder Master-Detail mit TableView). Dazu ein Button „Salden aktualisieren“.

Das Feature ist klein. Es eignet sich gut, um zu üben, wie präzise man Claude die Oberfläche beschreiben muss.

### Zwischenschritt: TAN-Dialog

Schon der Abruf von Umsätzen kann wegen der starken Kundenauthentifizierung (PSD2) eine TAN verlangen, bei Überweisungen ist sie immer nötig. Den TAN-Dialog deshalb als eigenen, wiederverwendbaren Baustein bauen, bevor Umsätze und Überweisungen drankommen. Er muss mehrere Verfahren abdecken: TAN eingeben, Freigabe in der App, pushTAN.

### Feature 3: Kontoansicht mit Umsätzen und Filter

In zwei Aufträge aufteilen:

- **3a:** Umsätze abrufen, speichern und dabei Duplikate erkennen. Bei einem zweiten Abruf dürfen bereits bekannte Umsätze nicht doppelt gespeichert werden. Claude dafür gezielt Tests schreiben lassen, denn das ist die heikelste Stelle.
- **3b:** Die Ansicht selbst. Oben die Kontodaten, ein Filterbereich mit Zeitraum, Betrag von/bis, Suchtext in Gegenpartei und Verwendungszweck sowie Ein- und Ausgang, darunter eine TableView mit Summenzeile.

> Kapsle den Filter in einem eigenen Objekt `UmsatzFilter` und wende ihn über eine `FilteredList` an. Leg ihn so an, dass er sich später speichern lässt.

### Feature 4: Überweisungen

> Baue einen Überweisungsdialog: Auftraggeberkonto wählen, Empfänger, IBAN, BIC (optional), Betrag, Verwendungszweck, optional Termin. Validiere die IBAN mit Prüfsumme. Vor dem Absenden kommt eine Bestätigungsansicht mit allen Daten, danach der TAN-Dialog. Mach zuerst nur die Mock-Anbindung.

Sich hier unbedingt zeigen lassen, welche Validierungen greifen, und die Fehlerfälle selbst testen.

### Feature 5: Echte FinTS-Anbindung

Erst ganz am Ende, mit einem echten Konto, und bei Überweisungen zunächst mit Kleinstbeträgen.

## Tipps für die Arbeit mit Claude Code

- **Eigene Befehle anlegen:** Wiederkehrende Abläufe als eigene Slash-Befehle ablegen (Markdown-Dateien unter `.claude/commands/`), z. B. `/feature`, der immer die Schleife aus Plan, Tests, Implementierung und Review anstößt.
- **Visuell arbeiten:** Claude Screenshots oder Skizzen geben, wie ein Dialog aussehen soll. Das spart viele Korrekturrunden.
- **Kontext klein halten:** Bei langen Sitzungen fasst `/compact` den bisherigen Verlauf zusammen. Für jedes neue Feature ist `/clear` besser.
- **Präzise Prompts schreiben:** „Mach eine Umsatzansicht“ liefert ein generisches Ergebnis. „Spalten Datum, Gegenpartei, Verwendungszweck, Betrag; Doppelklick öffnet Details“ liefert, was man will.
- **Diffs lesen:** Gerade bei Geldbeträgen, Datumslogik und Sicherheit nichts ungelesen übernehmen. Bei Banking-Software ist Claude ein schneller Entwickler, ersetzt aber nicht die eigene Kontrolle.
