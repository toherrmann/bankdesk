package de.bankdesk.demo;

import de.bankdesk.service.AccountService;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.BankAccessForm;
import de.bankdesk.service.BankAccessService;
import de.bankdesk.service.BookingRow;
import de.bankdesk.service.PinStore;
import javafx.application.Platform;
import javafx.scene.Node;
import javafx.scene.control.ComboBox;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfSystemProperty;

import java.nio.file.Path;
import java.util.List;
import java.util.stream.Stream;

/**
 * Nimmt die Demo-GIFs für Marketing auf: {@code ./gradlew demoGifs}, Ausgabe unter {@code build/demo}.
 * Läuft nicht mit {@code ./gradlew test}. Alle Daten kommen von der Mock-Bank (erfundene Testdaten).
 */
@EnabledIfSystemProperty(named = "bankdesk.demo", matches = "true")
class DemoGifs {

    static final int WIDTH = 1920;
    static final int HEIGHT = 1080;
    static final Path OUT = Path.of(System.getProperty("bankdesk.demo.out", "build/demo")).toAbsolutePath();

    private DemoApp app;
    private Recorder rec;
    private Ui ui;

    @Test
    void aufnehmen() {
        // Neutraler Ordner für die DATEV-Exportdatei: Pfade erscheinen im Film (Dialog, Statusleiste).
        Path home = Path.of("/tmp/erika");
        try {
            java.nio.file.Files.createDirectories(home);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        System.setProperty("user.home", home.toString());
        Platform.startup(() -> { });
        Platform.setImplicitExit(false);
        app = DemoApp.start(WIDTH, HEIGHT);
        try {
            rec = new Recorder(app.stage, WIDTH, HEIGHT);
            ui = new Ui(app.stage, rec);
            zugangAnlegen();
            kontenrundruf();
            umsaetze();
            ueberweisung();
            depot();
            dauerauftraege();
            kontoauszuege();
            kontenplanUndRegeln();
            datevExport();
        } finally {
            app.stop();
        }
    }

    private <T> T bean(Class<T> type) {
        return app.context.getBean(type);
    }

    private void nav(String id) {
        ui.click(ui.find("#" + id));
        rec.hold(500);
    }

    // ---- 1: Bank-Zugang anlegen --------------------------------------------------------------

    private void zugangAnlegen() {
        rec.hold(1200);
        ui.click(ui.button("Neuer Zugang …"));
        ui.awaitDialog("Neuer Bank-Zugang");
        rec.hold(700);
        ui.type(ui.inDialog("#nameField"), "Hausbank");
        ui.type(ui.inDialog("#bankCodeField"), "12345678");
        ui.type(ui.inDialog("#userIdField"), "erika.mustermann");
        ui.type(ui.inDialog("#fintsUrlField"), "https://fints.hausbank.example/fints");
        rec.hold(900);
        ui.click(ui.button("Speichern"));
        ui.awaitNoDialog();
        rec.hold(2200);
        save("01-bank-zugang-anlegen");

        // zweiter Zugang ohne Kamera, PIN schon im (Demo-)Schlüsselbund
        Fx.run(() -> bean(BankAccessService.class).save(null, new BankAccessForm("Direktbank", "87654321",
                "erika.m", "https://banking.direktbank.example/fints")));
        bean(PinStore.class).save("87654321", "erika.m", "demo-pin".toCharArray());
    }

    // ---- 2: Kontenrundruf mit PIN und TAN -----------------------------------------------------

    private void kontenrundruf() {
        nav("accountsNav");
        rec.hold(800);
        ui.click(ui.button("Kontenrundruf"));
        // Reihenfolge der Abfragen folgt den Zugängen: PIN (nur Hausbank, Direktbank hat sie gespeichert), TAN
        String[] tans = {"482915", "731046", "150372"};
        int tanIndex = 0;
        while (true) {
            // Titel mit Zugang, z. B. „TAN-Abfrage – Direktbank“ (TanTarget)
            ui.await("Rückfrage", () -> Stream.of("PIN-Abfrage", "TAN-Abfrage", "Kontenrundruf")
                    .anyMatch(String.valueOf(ui.dialogTitle())::startsWith));
            String title = ui.dialogTitle();
            if (title.startsWith("Kontenrundruf")) {
                break;
            }
            rec.hold(1000);
            if (title.startsWith("PIN-Abfrage")) {
                ui.type(ui.inDialog("#pinField"), "123456");
                rec.hold(500);
                ui.click(ui.button("Verbinden"));
            } else {
                ui.type(ui.inDialog("#tanField"), tans[tanIndex++ % tans.length]);
                rec.hold(300);
                ui.click(ui.button("Bestätigen"));
            }
            ui.await("Dialog zu", () -> !title.equals(ui.dialogTitle()) || true);
            Fx.sleep(300);
        }
        rec.hold(4000);
        screenshot("2-kontenrundruf");
        ui.click(ui.button("Schließen"));
        ui.awaitNoDialog();
        rec.hold(3000);
        screenshot("3-konten");
        save("02-kontenrundruf");
    }

    // ---- 3: Umsätze filtern und ansehen -------------------------------------------------------

    private void umsaetze() {
        nav("accountsNav");
        Node table = ui.find("#accountTable");
        ui.doubleClickRow(ui.<AccountView>row(table, a -> "Girokonto".equals(a.name())
                && a.accessName().equals("Hausbank")));
        rec.hold(2500);
        ui.type(ui.find("#searchField"), "Supermarkt");
        rec.hold(2500);
        ui.type(ui.find("#searchField"), "");
        @SuppressWarnings("unchecked")
        ComboBox<Object> direction = (ComboBox<Object>) ui.find("#directionBox");
        ui.choose(direction, Fx.call(() -> direction.getItems().get(1)));
        rec.hold(2500);
        ui.choose(direction, Fx.call(() -> direction.getItems().get(0)));
        Node bookings = ui.find("#bookingTable");
        ui.doubleClickRow(ui.<BookingRow>row(bookings, b -> !b.pending() && b.counterparty() != null
                && b.counterparty().startsWith("Hausverwaltung")));
        ui.awaitDialog("Umsatz");
        rec.hold(3500);
        ui.click(ui.button("Abbrechen"));
        ui.awaitNoDialog();
        rec.hold(1500);
        save("03-umsaetze");
    }

    // ---- 4: Echtzeitüberweisung ----------------------------------------------------------------

    private void ueberweisung() {
        ui.click(ui.button("Überweisung …"));
        ui.awaitDialog("Überweisung");
        rec.hold(800);
        ui.type(ui.inDialog("#recipientNameField"), "Max Mustermann");
        ui.type(ui.inDialog("#ibanField"), "DE14 1234 5678 0000 0047 11");
        rec.hold(600);
        ui.type(ui.inDialog("#amountField"), "249,90");
        ui.type(ui.inDialog("#purposeField"), "Rechnung 2026-117");
        ui.click(ui.inDialog("#instantCheck"));
        rec.hold(900);
        ui.click(ui.inDialog("#nextButton"));
        rec.hold(3500);
        screenshot("4-ueberweisung");
        ui.click(ui.inDialog("#confirmButton"));
        tan("905518");
        ui.awaitNoDialog();
        rec.hold(3500);
        save("04-echtzeitueberweisung");
    }

    private void tan(String tan) {
        ui.awaitDialog("TAN-Abfrage");
        rec.hold(1200);
        ui.type(ui.inDialog("#tanField"), tan);
        rec.hold(300);
        ui.click(ui.button("Bestätigen"));
    }

    // ---- 5: Depot -----------------------------------------------------------------------------

    private void depot() {
        nav("depotNav");
        rec.hold(2500);
        ui.click(ui.button("Depot abrufen"));
        ui.await("Abruf fertig", () -> !Fx.call(() -> ui.find("#fetchButton").isDisabled()) && runnerIdle());
        rec.hold(3500);
        screenshot("5-depot");
        save("05-depot");
    }

    private boolean runnerIdle() {
        return !bean(de.bankdesk.ui.BankTaskRunner.class).runningProperty().get();
    }

    // ---- 6: Daueraufträge ----------------------------------------------------------------------

    private void dauerauftraege() {
        nav("ordersNav");
        @SuppressWarnings("unchecked")
        ComboBox<Object> accounts = (ComboBox<Object>) ui.find("#accountBox");
        Object hausbankGiro = Fx.call(() -> accounts.getItems().stream()
                .filter(item -> item.toString().contains("Hausbank") || (item instanceof AccountView a
                        && a.accessName().equals("Hausbank") && a.name().equals("Girokonto")))
                .findFirst().orElse(accounts.getItems().getFirst()));
        ui.choose(accounts, hausbankGiro);
        rec.hold(1000);
        ui.click(ui.button("Abrufen"));
        ui.await("Abruf fertig", this::runnerIdle);
        rec.hold(2500);
        ui.click(ui.button("Neuer Dauerauftrag …"));
        ui.awaitDialog("Neuer Dauerauftrag");
        rec.hold(700);
        ui.type(ui.inDialog("#recipientNameField"), "Sportverein Beispiel e.V.");
        ui.type(ui.inDialog("#ibanField"), "DE89 3704 0044 0532 0130 00");
        ui.type(ui.inDialog("#amountField"), "25,00");
        javafx.scene.control.DatePicker first = (javafx.scene.control.DatePicker) ui.inDialog("#firstDatePicker");
        rec.moveTo(first);
        rec.clickMark();
        Fx.run(() -> first.setValue(java.time.LocalDate.now().withDayOfMonth(1).plusMonths(1)));
        rec.hold(400);
        ui.type(ui.inDialog("#purposeField"), "Mitgliedsbeitrag Erika Mustermann");
        rec.hold(800);
        ui.click(ui.inDialog("#nextButton"));
        rec.hold(3000);
        ui.click(ui.inDialog("#confirmButton"));
        tan("267341");
        ui.awaitNoDialog();
        ui.await("Auftrag fertig", this::runnerIdle);
        rec.hold(3500);
        save("06-dauerauftraege");
    }

    // ---- 7: Kontoauszüge -----------------------------------------------------------------------

    private void kontoauszuege() {
        nav("statementsNav");
        rec.hold(1200);
        ui.click(ui.button("Abrufen"));
        tan("618204");
        ui.awaitNoDialog();
        ui.await("Abruf fertig", this::runnerIdle);
        rec.hold(4000);
        save("07-kontoauszuege");
    }

    // ---- 8: Kontenplan importieren, Regeln, Regel anwenden -------------------------------------

    private void kontenplanUndRegeln() {
        Path csv = OUT.resolve("SKR03.csv");
        try {
            java.nio.file.Files.writeString(csv, String.join("\r\n",
                    "Kontonummer;Kontobezeichnung",
                    "1200;\"Bank\"",
                    "1360;\"Geldtransit\"",
                    "1800;\"Privatentnahmen allgemein\"",
                    "1890;\"Privateinlagen\"",
                    "2650;\"Sonstige Zinsen und ähnliche Erträge\"",
                    "4210;\"Miete\"",
                    "4240;\"Gas, Strom, Wasser\"",
                    "4530;\"Laufende Kfz-Betriebskosten\"",
                    "4650;\"Bewirtungskosten\"",
                    "4660;\"Reisekosten Arbeitnehmer\"",
                    "4920;\"Telefon\"",
                    "4980;\"Sonstiger Betriebsbedarf\"",
                    "8400;\"Erlöse 19 % USt\"") + "\r\n", java.nio.charset.StandardCharsets.UTF_8);
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        nav("chartsNav");
        rec.hold(1000);
        // wie Drag & Drop der Datei auf den Bereich
        Object charts = bean(de.bankdesk.ui.ChartsOfAccountsController.class);
        Fx.later(() -> invoke(charts, "importFile", csv));
        ui.awaitDialog("Kontenplan importieren");
        rec.hold(3500);
        ui.click(ui.button("Importieren"));
        ui.awaitNoDialog();
        Node chartTable = ui.find("#chartTable");
        ui.clickRow(ui.row(chartTable, c -> true));
        rec.hold(3000);
        save("08-kontenplan-importieren");

        // Kontenplan und Sachkonto der Bankkonten, die übrigen Regeln ohne Kamera
        var chartService = bean(de.bankdesk.service.ChartOfAccountsService.class);
        long chartId = chartService.charts().getFirst().id();
        for (AccountView account : bean(AccountService.class).allAccounts()) {
            if (!"Mock Depot".equals(account.name())) {
                chartService.assignChart(account.id(), chartId);
            }
            if ("Girokonto".equals(account.name())) {
                chartService.assignLedgerAccount(account.id(), "1200");
            }
        }
        var rules = bean(de.bankdesk.service.LedgerRuleService.class);
        rule(rules, "Gehalt", de.bankdesk.domain.RuleField.COUNTERPARTY, "Arbeitgeber", "1890");
        rule(rules, "Miete", de.bankdesk.domain.RuleField.COUNTERPARTY, "Hausverwaltung", "4210");
        rule(rules, "Energie", de.bankdesk.domain.RuleField.COUNTERPARTY, "Stadtwerke", "4240");
        rule(rules, "Einkauf privat", de.bankdesk.domain.RuleField.COUNTERPARTY, "Supermarkt", "1800");
        rule(rules, "Büromaterial", de.bankdesk.domain.RuleField.COUNTERPARTY, "Versandhaus", "4980");
        rule(rules, "Tanken", de.bankdesk.domain.RuleField.COUNTERPARTY, "Tankstelle", "4530");
        rule(rules, "Übernachtung", de.bankdesk.domain.RuleField.COUNTERPARTY, "Hotel", "4660");
        rule(rules, "Kreditkartenausgleich", de.bankdesk.domain.RuleField.PURPOSE, "Ausgleich Kreditkarte", "1360");
        rule(rules, "Zinsen", de.bankdesk.domain.RuleField.PURPOSE, "Zinsen", "2650");

        nav("rulesNav");
        rec.hold(2000);
        ui.click(ui.button("Neue Regel …"));
        ui.awaitDialog("Neue Regel");
        rec.hold(700);
        ui.type(ui.inDialog("#nameField"), "Bewirtung");
        ui.choose(ui.inDialog(".condition-field"), de.bankdesk.domain.RuleField.COUNTERPARTY);
        ui.choose(ui.inDialog(".condition-operator"), de.bankdesk.domain.RuleOperator.CONTAINS);
        ui.type(ui.inDialog(".condition-pattern"), "Café");
        ui.choose(ui.inDialog("#directionBox"), de.bankdesk.domain.RuleDirection.OUTGOING);
        ui.type(ui.inDialog("#ledgerField"), "4650");
        ui.type(ui.inDialog("#purposeField"), "Bewirtung Geschäftspartner");
        rec.hold(1500);
        ui.click(ui.button("Speichern"));
        // Rückfrage nach dem Speichern: Regel gleich auf die vorhandenen Umsätze anwenden
        ui.awaitDialog("Regel anwenden");
        rec.hold(1500);
        ui.click(ui.button("Jetzt anwenden"));
        ui.awaitNoDialog();
        rec.hold(1500);
        // die übrigen, ohne Kamera angelegten Regeln (Sachkonten für den DATEV-Export)
        ui.click(ui.button("Regel anwenden"));
        rec.hold(3500);
        nav("bookingsNav");
        rec.hold(4500);
        screenshot("1-umsaetze");
        save("09-regeln");
    }

    private static void rule(de.bankdesk.service.LedgerRuleService rules, String name,
                             de.bankdesk.domain.RuleField field, String pattern, String ledger) {
        rules.save(null, new de.bankdesk.service.LedgerRuleForm(name, null, field,
                de.bankdesk.domain.RuleOperator.CONTAINS, pattern, de.bankdesk.domain.RuleDirection.ANY, ledger, true));
    }

    private static void invoke(Object target, String method, Path argument) {
        try {
            var m = target.getClass().getDeclaredMethod(method, Path.class);
            m.setAccessible(true);
            m.invoke(target, argument);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    // ---- 10: DATEV-Export ----------------------------------------------------------------------

    private void datevExport() {
        // Datei aus einem früheren Lauf würde eine Rückfrage zum Überschreiben auslösen
        try {
            java.nio.file.Files.deleteIfExists(Path.of(System.getProperty("user.home"), "EXTF_Buchungsstapel.csv"));
        } catch (java.io.IOException e) {
            throw new java.io.UncheckedIOException(e);
        }
        rec.hold(800);
        ui.click(ui.button("DATEV-Export …"));
        ui.awaitDialog("DATEV-Export");
        rec.hold(1500);
        ui.type(ui.inDialog("#consultantField"), "1001");
        ui.type(ui.inDialog("#clientField"), "10001");
        rec.hold(3500);
        ui.click(ui.button("Exportieren"));
        ui.awaitNoDialog();
        rec.hold(3500);
        save("10-datev-export");
    }

    /**
     * Screenshot ohne Mauszeiger für die Software-Verwaltung unter Linux (AppStream, Feature 42): nach
     * {@code docs/screenshots} kopieren und committen; die Metainfo verweist auf die Projektseite.
     */
    private void screenshot(String name) {
        rec.writePng(OUT.resolve("screenshots/" + name + ".png"));
    }

    private void save(String name) {
        rec.writePng(OUT.resolve("png/" + name + ".png"));
        rec.writeGif(OUT.resolve(name + ".gif"));
    }

}
