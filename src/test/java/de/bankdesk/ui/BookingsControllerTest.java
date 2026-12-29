package de.bankdesk.ui;

import de.bankdesk.domain.BankAccess;
import de.bankdesk.service.AccountService;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.BankAccessService;
import de.bankdesk.service.BookingCsvReader;
import de.bankdesk.service.BookingImportService;
import de.bankdesk.service.BookingImportService.BookingImportResult;
import de.bankdesk.service.BookingQueryService;
import de.bankdesk.domain.BookingSource;
import de.bankdesk.service.BookingRow;
import de.bankdesk.service.RunningBalance;
import de.bankdesk.service.LedgerAccountService;
import de.bankdesk.service.ValidationException;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.scene.control.ComboBox;
import javafx.scene.control.TextField;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TablePosition;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(ApplicationExtension.class)
class BookingsControllerTest {

    private static final AccountView GIRO = new AccountView(7L, 1L, "Testbank", "Girokonto", "Girokonto",
            "DE40123456780000123456", null, "EUR", null, new BigDecimal("2246.50"), null, null, 5L, "SKR03");

    private final AccountService accountService = mock(AccountService.class);
    private final BookingQueryService bookingQueryService = mock(BookingQueryService.class);
    private final BankAccessService accessService = mock(BankAccessService.class);
    private final LedgerAccountService ledgerAccountService = mock(LedgerAccountService.class);
    private final DialogService dialogs = mock(DialogService.class);
    private final ReadOnlyBooleanWrapper running = new ReadOnlyBooleanWrapper(false);
    private final BookingImportService importService = mock(BookingImportService.class);
    private final StatusInfo statusInfo = new StatusInfo();
    private BankActions actions;
    private BookingsController controller;

    private static BookingRow row(long id, String date, String amount, String counterparty, String purpose) {
        LocalDate day = LocalDate.parse(date);
        return new BookingRow(id, day, day, new BigDecimal(amount), "EUR", counterparty, null, purpose, null, null, null, null, null);
    }

    private static RunningBalance.Value balance(String amount, RunningBalance.Source source, String calculated) {
        return new RunningBalance.Value(new BigDecimal(amount), source, calculated == null ? null
                : new BigDecimal(calculated));
    }

    @Start
    void start(Stage stage) {
        BankAccess access = new BankAccess();
        access.setId(1L);
        access.setName("Testbank");
        when(accessService.findAll()).thenReturn(List.of(access));
        when(accountService.accounts(1L)).thenReturn(List.of(GIRO));
        when(accountService.account(7L)).thenReturn(Optional.of(GIRO));
        when(bookingQueryService.bookings(7L)).thenReturn(List.of(
                row(3, "2026-11-10", "-3.50", "Café Bohne", "Kartenzahlung")
                        .withBalance(balance("1746.50", RunningBalance.Source.CALCULATED, null)),
                row(2, "2026-11-03", "-950.00", "Hausverwaltung Schmidt", "Miete")
                        .withBalance(balance("1750.00", RunningBalance.Source.GAP, "2250.00")),
                row(1, "2026-11-01", "3200.00", "Arbeitgeber GmbH", "Gehalt")
                        .withBalance(balance("3200.00", RunningBalance.Source.BANK, null))));

        actions = mock(BankActions.class);
        when(actions.runningProperty()).thenReturn(running.getReadOnlyProperty());
        controller = new BookingsController(accessService, accountService, bookingQueryService,
                ledgerAccountService, actions, dialogs, importService, statusInfo);
        FxTestSupport.show(stage, "/fxml/bookings.fxml", controller);
        controller.showAccount(7L);
    }

    @SuppressWarnings("unchecked")
    private TableView<BookingRow> table(FxRobot robot) {
        return robot.lookup("#bookingTable").queryAs(TableView.class);
    }

    private String totals(FxRobot robot) {
        return robot.lookup("#totalsLabel").queryAs(Label.class).getText();
    }

    @Test
    void zeigtUmsaetzeUndSummen(FxRobot robot) {
        assertThat(table(robot).getItems()).hasSize(3);
        assertThat(robot.lookup("#accountTitle").queryAs(Label.class).getText()).isEqualTo("Girokonto");
        assertThat(totals(robot)).contains("3 Umsätze", "3.200,00 €", "-953,50 €", "2.246,50 €");
    }

    @Test
    void suchtextFiltertTabelleUndSummen(FxRobot robot) {
        robot.clickOn("#searchField").write("miete");

        assertThat(table(robot).getItems()).extracting(BookingRow::id).containsExactly(2L);
        assertThat(totals(robot)).contains("1 Umsatz", "-950,00 €");
    }

    @Test
    void richtungUndZuruecksetzen(FxRobot robot) {
        ComboBox<?> direction = robot.lookup("#directionBox").queryAs(ComboBox.class);
        robot.interact(() -> direction.getSelectionModel().select(1)); // Eingänge

        assertThat(table(robot).getItems()).extracting(BookingRow::id).containsExactly(1L);

        robot.clickOn("#resetFilterButton");
        WaitForAsyncUtils.waitForFxEvents();
        assertThat(table(robot).getItems()).hasSize(3);
    }

    @Test
    void ungueltigerBetragImFilterWirdMarkiert(FxRobot robot) {
        robot.clickOn("#minAmountField").write("abc");

        assertThat(robot.lookup("#minAmountField").query().getStyleClass()).contains("invalid");
        assertThat(table(robot).getItems()).hasSize(3);

        TextField field = robot.lookup("#minAmountField").queryAs(TextField.class);
        robot.interact(field::clear);
        robot.clickOn(field).write("100");
        assertThat(robot.lookup("#minAmountField").query().getStyleClass()).doesNotContain("invalid");
        assertThat(table(robot).getItems()).extracting(BookingRow::id).containsExactly(2L, 1L);
    }

    @Test
    void verwendungszweckSpalteZeigtDenAufbereitetenText(FxRobot robot) {
        BookingRow row = new BookingRow(9, LocalDate.of(2026, 11, 20), null, new BigDecimal("-1.00"), "EUR", "X",
                null, "EREF+NOTPROVIDED SVWZ+Miete", null, null, null, null, BookingSource.BANK, false,
                new de.bankdesk.service.filter.SepaPurpose("Miete", null, null, null, null, null, null));
        @SuppressWarnings("unchecked")
        TableColumn<BookingRow, String> purpose = (TableColumn<BookingRow, String>) table(robot).getColumns().get(2);

        assertThat(purpose.getCellObservableValue(row).getValue()).isEqualTo("Miete");
    }

    @Test
    void spaltenStimmen(FxRobot robot) {
        assertThat(table(robot).getColumns()).extracting(TableColumn::getText).containsExactly(
                "Buchung", "Empfänger/ Auftraggeber", "Verwendungszweck", "Betrag", "Saldo", "Konto", "Kontobezeichnung");
        assertThat(table(robot).isEditable()).isTrue();
        assertThat(table(robot).getColumns()).filteredOn(TableColumn::isEditable)
                .extracting(TableColumn::getText).containsExactly("Konto");
    }

    @Test
    void sachkontoEingebenSpeichertUndZeigtBezeichnung(FxRobot robot) {
        BookingRow miete = row(2, "2026-11-03", "-950.00", "Hausverwaltung Schmidt", "Miete");
        BookingRow updated = new BookingRow(2, miete.bookingDate(), miete.valueDate(), miete.amount(), "EUR",
                miete.counterparty(), null, miete.purpose(), null, null, "4210", "Miete (Raumkosten)", null);
        when(ledgerAccountService.assign(2L, "4210")).thenReturn(updated);

        commit(robot, 2L, "4210");

        verify(ledgerAccountService).assign(2L, "4210");
        assertThat(table(robot).getItems()).filteredOn(r -> r.id() == 2L)
                .extracting(BookingRow::ledgerAccountNumber, BookingRow::ledgerAccountName)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("4210", "Miete (Raumkosten)"));
        assertThat(table(robot).getItems()).hasSize(3);
    }

    @Test
    void ungueltigeKontonummerLaesstZeileUnveraendert(FxRobot robot) {
        when(ledgerAccountService.assign(anyLong(), anyString()))
                .thenThrow(new ValidationException(List.of("Die Kontonummer darf nur aus Ziffern bestehen.")));

        commit(robot, 2L, "abc");

        assertThat(table(robot).getItems()).filteredOn(r -> r.id() == 2L)
                .extracting(BookingRow::ledgerAccountNumber).containsOnlyNulls();
        robot.interact(() -> robot.lookup(".dialog-pane").tryQuery().ifPresent(
                pane -> pane.getScene().getWindow().hide()));
    }

    /** Simuliert das Bestätigen einer Eingabe in der Konto-Zelle. */
    @SuppressWarnings("unchecked")
    private void commit(FxRobot robot, long id, String value) {
        TableView<BookingRow> table = table(robot);
        TableColumn<BookingRow, String> column = (TableColumn<BookingRow, String>) table.getColumns().get(5);
        robot.interact(() -> {
            int index = 0;
            while (table.getItems().get(index).id() != id) {
                index++;
            }
            column.getOnEditCommit().handle(new TableColumn.CellEditEvent<>(table,
                    new TablePosition<>(table, index, column), TableColumn.editCommitEvent(), value));
        });
    }

    @Test
    void kontonummerMitVierZiffernPasstInsEingabefeld(FxRobot robot) {
        TableView<BookingRow> table = table(robot);
        @SuppressWarnings("unchecked")
        TableColumn<BookingRow, String> column = (TableColumn<BookingRow, String>) table.getColumns().get(5);
        robot.interact(() -> table.edit(0, column));
        WaitForAsyncUtils.waitForFxEvents();

        TextField editor = robot.lookup(".table-cell .text-field").queryAs(TextField.class);
        robot.interact(() -> editor.setText("4210"));
        WaitForAsyncUtils.waitForFxEvents();

        javafx.scene.text.Text digits = new javafx.scene.text.Text("4210");
        digits.setFont(editor.getFont());
        double available = editor.getWidth() - editor.getInsets().getLeft() - editor.getInsets().getRight();
        assertThat(available).isGreaterThan(digits.getLayoutBounds().getWidth());
        robot.interact(() -> table.edit(-1, null));
    }

    @Test
    void zeigtBezeichnungDesSachkontosSchonWaehrendDerEingabe(FxRobot robot) {
        when(ledgerAccountService.ledgerAccountName(org.mockito.ArgumentMatchers.anyLong(), anyString()))
                .thenReturn(Optional.empty());
        when(ledgerAccountService.ledgerAccountName(5L, "4210")).thenReturn(Optional.of("Miete"));
        TableView<BookingRow> table = table(robot);
        @SuppressWarnings("unchecked")
        TableColumn<BookingRow, String> number = (TableColumn<BookingRow, String>) table.getColumns().get(5);
        @SuppressWarnings("unchecked")
        TableColumn<BookingRow, String> name = (TableColumn<BookingRow, String>) table.getColumns().get(6);
        robot.interact(() -> table.edit(1, number));
        WaitForAsyncUtils.waitForFxEvents();
        TextField editor = robot.lookup(".table-cell .text-field").queryAs(TextField.class);

        robot.interact(() -> editor.setText("421"));
        assertThat(name.getCellData(1)).isNull();
        robot.interact(() -> editor.setText("4210"));
        assertThat(name.getCellData(1)).isEqualTo("Miete");
        assertThat(name.getCellData(0)).isNull();

        robot.interact(() -> table.edit(-1, null));
        assertThat(name.getCellData(1)).isNull();
    }

    @Test
    void buchstabenZeigenVorschlaegeEnterWaehltDannSpeichert(FxRobot robot) {
        when(ledgerAccountService.ledgerAccountName(org.mockito.ArgumentMatchers.anyLong(), anyString()))
                .thenReturn(Optional.empty());
        when(ledgerAccountService.search(5L, "Miete")).thenReturn(
                List.of(new de.bankdesk.service.LedgerAccountSuggestion("4210", "Miete", null)));
        TableView<BookingRow> table = table(robot);
        @SuppressWarnings("unchecked")
        TableColumn<BookingRow, String> number = (TableColumn<BookingRow, String>) table.getColumns().get(5);
        BookingRow row = table.getItems().get(1);
        long id = row.id();
        when(ledgerAccountService.assign(id, "4210")).thenReturn(row);
        robot.interact(() -> table.edit(1, number));
        WaitForAsyncUtils.waitForFxEvents();
        TextField editor = robot.lookup(".table-cell .text-field").queryAs(TextField.class);

        robot.interact(() -> editor.setText("Miete"));
        WaitForAsyncUtils.waitForFxEvents();
        assertThat(LedgerAccountSuggest.isShowing(editor)).isTrue();

        enter(robot, editor);
        assertThat(editor.getText()).isEqualTo("4210");
        assertThat(table.getEditingCell()).isNotNull();
        verify(ledgerAccountService, org.mockito.Mockito.never()).assign(anyLong(), anyString());

        enter(robot, editor);
        verify(ledgerAccountService).assign(id, "4210");
    }

    private static void enter(FxRobot robot, TextField editor) {
        FxTestSupport.key(robot, editor, javafx.scene.input.KeyCode.ENTER);
    }

    @Test
    void kontextmenueRegelAusUmsatzOeffnetDenDialogVorbelegt(FxRobot robot) {
        when(accountService.allAccounts()).thenReturn(List.of(GIRO));
        when(dialogs.newRule(any(), any(), any(), any())).thenReturn(Optional.of(new RuleDialogController.RuleSaved(3L, null)));
        TableView<BookingRow> table = table(robot);
        BookingRow miete = table.getItems().stream().filter(r -> r.id() == 2L).findFirst().orElseThrow();
        javafx.scene.control.TableRow<?> row = robot.lookup("#bookingTable .table-row-cell").queryAllAs(javafx.scene.control.TableRow.class)
                .stream().filter(r -> r.getItem() == miete).findFirst().orElseThrow();

        robot.interact(() -> table.getSelectionModel().select(miete));
        assertThat(row.getContextMenu().getItems()).extracting(javafx.scene.control.MenuItem::getText)
                .containsExactly("Regel aus Umsatz erstellen …", "Sachkonten löschen");
        robot.interact(() -> row.getContextMenu().getItems().getFirst().fire());

        verify(dialogs).newRule(any(), eq(List.of(GIRO)), eq(new de.bankdesk.service.LedgerRuleForm(null, 7L,
                de.bankdesk.domain.RuleField.COUNTERPARTY, de.bankdesk.domain.RuleOperator.CONTAINS,
                "Hausverwaltung Schmidt", de.bankdesk.domain.RuleDirection.ANY, null, true)), eq(miete.displayPurpose()));
        assertThat(statusInfo.getMessage().text()).contains("Regel anwenden");
    }

    @Test
    void regelAusUmsatzGleichAngewendetLaedtDieUmsaetzeNeu(FxRobot robot) {
        when(accountService.allAccounts()).thenReturn(List.of(GIRO));
        when(dialogs.newRule(any(), any(), any(), any())).thenReturn(Optional.of(new RuleDialogController.RuleSaved(3L, 2)));
        TableView<BookingRow> table = table(robot);
        BookingRow miete = table.getItems().stream().filter(r -> r.id() == 2L).findFirst().orElseThrow();
        javafx.scene.control.TableRow<?> row = robot.lookup("#bookingTable .table-row-cell")
                .queryAllAs(javafx.scene.control.TableRow.class).stream().filter(r -> r.getItem() == miete)
                .findFirst().orElseThrow();
        robot.interact(() -> table.getSelectionModel().select(miete));
        org.mockito.Mockito.clearInvocations(bookingQueryService);

        robot.interact(() -> row.getContextMenu().getItems().getFirst().fire());

        assertThat(statusInfo.getMessage().text()).contains("2 Umsätze geändert.");
        verify(bookingQueryService).bookings(7L);
    }

    /** Zeigt Umsätze mit Sachkonten an (1 und 3 mit, 2 ohne) und liefert die Zeile des Umsatzes. */
    private javafx.scene.control.TableRow<?> withLedgerAccounts(FxRobot robot, long rowId) {
        when(bookingQueryService.bookings(7L)).thenReturn(List.of(
                ledger(row(3, "2026-11-10", "-3.50", "Café Bohne", "Kartenzahlung"), "4650"),
                row(2, "2026-11-03", "-950.00", "Hausverwaltung Schmidt", "Miete"),
                ledger(row(1, "2026-11-01", "3200.00", "Arbeitgeber GmbH", "Gehalt"), "8400")));
        robot.interact(() -> controller.showAccount(7L));
        return robot.lookup("#bookingTable .table-row-cell").queryAllAs(javafx.scene.control.TableRow.class).stream()
                .filter(r -> r.getItem() != null && ((BookingRow) r.getItem()).id() == rowId).findFirst().orElseThrow();
    }

    private static BookingRow ledger(BookingRow row, String number) {
        return new BookingRow(row.id(), row.bookingDate(), row.valueDate(), row.amount(), row.currency(),
                row.counterparty(), null, row.purpose(), null, null, number, "Konto " + number, null);
    }

    private static void showing(javafx.scene.control.ContextMenu menu) {
        menu.getOnShowing().handle(null);
    }

    @Test
    void mehrereMarkiertSachkontenLoeschenNachRueckfrage(FxRobot robot) {
        javafx.scene.control.TableRow<?> row = withLedgerAccounts(robot, 3L);
        TableView<BookingRow> table = table(robot);
        assertThat(table.getSelectionModel().getSelectionMode()).isEqualTo(javafx.scene.control.SelectionMode.MULTIPLE);
        robot.interact(() -> table.getSelectionModel().selectAll());
        when(dialogs.confirm(any(), any(), any(), any())).thenReturn(true);
        when(ledgerAccountService.clearLedgerAccounts(any())).thenReturn(2);

        javafx.scene.control.ContextMenu menu = row.getContextMenu();
        robot.interact(() -> showing(menu));
        assertThat(menu.getItems().get(0).isDisable()).as("Regel nur bei einem Umsatz").isTrue();
        assertThat(menu.getItems().get(1).getText()).isEqualTo("Sachkonten löschen (2 Umsätze)");
        assertThat(menu.getItems().get(1).isDisable()).isFalse();
        robot.interact(() -> menu.getItems().get(1).fire());

        verify(dialogs).confirm(any(), eq("Sachkonten löschen"), any(), org.mockito.ArgumentMatchers.contains("2 Umsätzen"));
        verify(ledgerAccountService).clearLedgerAccounts(List.of(3L, 1L));
        assertThat(table.getItems()).allMatch(b -> b.ledgerAccountNumber() == null);
        assertThat(statusInfo.getMessage().text()).contains("2 Umsätze");
    }

    @Test
    void sachkontenLoeschenAbgebrochenAendertNichts(FxRobot robot) {
        withLedgerAccounts(robot, 3L);
        TableView<BookingRow> table = table(robot);
        when(dialogs.confirm(any(), any(), any(), any())).thenReturn(false);

        robot.interact(() -> controller.clearLedgerAccounts(table.getItems()));

        verify(ledgerAccountService, never()).clearLedgerAccounts(any());
        assertThat(table.getItems()).filteredOn(b -> b.ledgerAccountNumber() != null).hasSize(2);
    }

    @Test
    void ohneSachkontoInDerAuswahlIstLoeschenGesperrt(FxRobot robot) {
        javafx.scene.control.TableRow<?> row = withLedgerAccounts(robot, 2L);
        TableView<BookingRow> table = table(robot);
        robot.interact(() -> table.getSelectionModel().clearAndSelect(table.getItems().indexOf(row.getItem())));

        robot.interact(() -> showing(row.getContextMenu()));

        assertThat(row.getContextMenu().getItems().get(0).isDisable()).isFalse();
        assertThat(row.getContextMenu().getItems().get(1).isDisable()).isTrue();
    }

    @Test
    void vormerkungHatKeinKontextmenue(FxRobot robot) {
        BookingRow pending = new BookingRow(0, LocalDate.of(2026, 11, 30), null, new BigDecimal("-5.00"), "EUR",
                "Bäcker", null, "Brötchen", null, null, null, null, null, true);
        robot.interact(() -> controller.createRuleFrom(pending));

        verify(dialogs, org.mockito.Mockito.never()).newRule(any(), any(), any(), any());
    }

    @Test
    void zeigtDenSaldoJeUmsatzMitHerkunftUndLuecke(FxRobot robot) {
        TableView<BookingRow> table = table(robot);
        TableColumn<BookingRow, ?> column = table.getColumns().get(4);
        assertThat(column.getText()).isEqualTo("Saldo");
        java.util.Map<Integer, javafx.scene.control.TableCell<?, ?>> cells = new java.util.HashMap<>();
        robot.lookup("#bookingTable .table-row-cell .table-cell").queryAll().stream()
                .filter(n -> n instanceof javafx.scene.control.TableCell<?, ?> c && c.getTableColumn() == column
                        && c.getTableRow() != null && c.getTableRow().getItem() != null)
                .forEach(n -> {
                    javafx.scene.control.TableCell<?, ?> c = (javafx.scene.control.TableCell<?, ?>) n;
                    cells.put(c.getTableRow().getIndex(), c);
                });

        assertThat(cells.get(0).getStyleClass()).contains("balance-calculated");
        assertThat(cells.get(1).getStyleClass()).contains("balance-gap");
        assertThat(cells.get(1).getGraphic()).isNotNull();
        assertThat(cells.get(1).getTooltip().getText()).contains("gerechnet", "fehlen Umsätze");
        assertThat(cells.get(2).getStyleClass()).doesNotContain("balance-calculated", "balance-gap");
        assertThat(cells.get(2).getText()).contains("3.200,00");
    }

    @Test
    void doppelklickAufUmsatzZeigtDieDetails(FxRobot robot) {
        robot.doubleClickOn("Hausverwaltung Schmidt");

        verify(dialogs).showBooking(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(GIRO),
                org.mockito.ArgumentMatchers.argThat(row -> row.id() == 2L));
    }

    @Test
    void gespeicherteDetailsErsetzenDieZeileMitSaldo(FxRobot robot) {
        BookingRow miete = row(2, "2026-11-03", "-950.00", "Hausverwaltung Schmidt", "Miete");
        BookingRow saved = new BookingRow(2, miete.bookingDate(), miete.valueDate(), miete.amount(), "EUR",
                miete.counterparty(), null, "Miete", null, null, "4210", "Miete", null, false,
                new de.bankdesk.service.filter.SepaPurpose("Miete Wohnung 3", null, null, null, null, null, null));
        when(dialogs.showBooking(any(), any(), any())).thenAnswer(inv -> Optional.of(saved.withBalance(
                ((BookingRow) inv.getArgument(2)).balance())));

        robot.doubleClickOn("Hausverwaltung Schmidt");

        BookingRow shown = table(robot).getItems().stream().filter(r -> r.id() == 2L).findFirst().orElseThrow();
        assertThat(shown.displayPurpose()).isEqualTo("Miete Wohnung 3");
        assertThat(shown.ledgerAccountNumber()).isEqualTo("4210");
        assertThat(shown.balance().amount()).isEqualByComparingTo("1750.00");
    }

    @Test
    void doppelklickInDerKontoSpalteStartetDieEingabeStattDerDetails(FxRobot robot) {
        TableView<BookingRow> table = table(robot);
        javafx.scene.Node cell = robot.lookup("#bookingTable .table-row-cell .table-cell").queryAll().stream()
                .filter(n -> n instanceof javafx.scene.control.TableCell<?, ?> c && c.getTableColumn() == table.getColumns().get(5)
                        && c.getTableRow() != null && c.getTableRow().getIndex() == 0)
                .findFirst().orElseThrow();

        robot.doubleClickOn(cell);

        org.mockito.Mockito.verifyNoInteractions(dialogs);
        robot.interact(() -> table.edit(-1, null));
    }

    @Test
    void vormerkungenKursivMitEigenerSummeUndOhneSachkonto(FxRobot robot) {
        LocalDate today = LocalDate.parse("2026-12-07");
        BookingRow pending = new BookingRow(0, today, today, new BigDecimal("-12.80"), "EUR", "Bäckerei Korn", null,
                "Kartenzahlung", null, null, null, null, null, true);
        when(bookingQueryService.bookings(7L)).thenReturn(List.of(pending,
                row(1, "2026-11-01", "3200.00", "Arbeitgeber GmbH", "Gehalt")));
        robot.interact(() -> controller.showAccount(7L));
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(totals(robot)).contains("1 Umsatz", "3.200,00 €", "vorgemerkt: 1 (-12,80 €)")
                .doesNotContain("(von");
        assertThat(robot.lookup(".booking-pending").queryAll()).hasSize(1);

        TableView<BookingRow> table = table(robot);
        @SuppressWarnings("unchecked")
        TableColumn<BookingRow, String> column = (TableColumn<BookingRow, String>) table.getColumns().get(5);
        robot.interact(() -> table.edit(0, column));
        WaitForAsyncUtils.waitForFxEvents();
        assertThat(robot.lookup(".table-cell .text-field").tryQuery()).isEmpty();
        robot.interact(() -> table.edit(-1, null));
    }

    @Test
    void kontenrundrufButton(FxRobot robot) {
        robot.clickOn("#roundCallButton");

        verify(actions).synchronizeAll(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.any());
    }

    @Test
    void importOeffnetDialogUndLaedtDanachNeu(FxRobot robot) {
        BookingCsvReader.CsvTable table = new BookingCsvReader.CsvTable("export.csv", "Buchungstag;Betrag\n");
        Path file = Path.of("export.csv");
        when(importService.read(file)).thenReturn(table);
        when(dialogs.importBookings(any(), eq(GIRO), eq(table)))
                .thenReturn(Optional.of(new BookingImportResult(85, 35)));
        assertThat(robot.lookup("#importButton").queryButton().isDisabled()).isFalse();

        robot.interact(() -> controller.importFile(file));

        verify(bookingQueryService, times(2)).bookings(7L);
        assertThat(statusInfo.getMessage().text()).contains("Import abgeschlossen", "85 Umsätze neu, 35 übersprungen");
    }

    @Test
    void datevExportUebergibtDenAktivenFilterUndMeldetDasErgebnis(FxRobot robot) {
        when(dialogs.datevExport(any(), eq(GIRO), any())).thenReturn(Optional.of(
                new de.bankdesk.service.datev.DatevExportResult(12, Path.of("/tmp/EXTF_Buchungsstapel.csv"))));
        robot.interact(() -> robot.lookup("#searchField").queryAs(javafx.scene.control.TextField.class)
                .setText("miete"));
        assertThat(robot.lookup("#datevButton").queryButton().isDisabled()).isFalse();

        robot.interact(() -> robot.lookup("#datevButton").queryButton().fire());

        verify(dialogs).datevExport(any(), eq(GIRO),
                org.mockito.ArgumentMatchers.argThat(filter -> "miete".equals(filter.text())));
        assertThat(statusInfo.getMessage().text()).contains("DATEV-Export abgeschlossen", "12 Umsätze");
    }

    @Test
    void datevExportGesperrtWaehrendEinesBankaufrufs(FxRobot robot) {
        robot.interact(() -> running.set(true));

        assertThat(robot.lookup("#datevButton").queryButton().isDisabled()).isTrue();
    }

    @Test
    void abgebrochenerImportLaedtNichtNeu(FxRobot robot) {
        BookingCsvReader.CsvTable table = new BookingCsvReader.CsvTable("export.csv", "");
        when(importService.read(any())).thenReturn(table);
        when(dialogs.importBookings(any(), any(), any())).thenReturn(Optional.empty());

        robot.interact(() -> controller.importFile(Path.of("export.csv")));

        verify(bookingQueryService, times(1)).bookings(7L);
        assertThat(statusInfo.getMessage()).isNull();
    }

    @Test
    void unlesbareDateiWirdGemeldet(FxRobot robot) {
        when(importService.read(any())).thenThrow(new ValidationException(List.of("Die Datei konnte nicht gelesen werden: weg")));

        robot.interact(() -> controller.importFile(Path.of("fehlt.csv")));

        verify(dialogs, never()).importBookings(any(), any(), any());
        assertThat(statusInfo.getMessage().warning()).isTrue();
        assertThat(statusInfo.getMessage().text()).contains("Die Datei konnte nicht gelesen werden");
    }

    @SuppressWarnings("unchecked")
    private TableView<AccountListEntry> accountList(FxRobot robot) {
        return robot.lookup("#accountList").queryAs(TableView.class);
    }

    private static javafx.scene.control.TableRow<?> listRow(FxRobot robot, java.util.function.Predicate<AccountListEntry> which) {
        return robot.lookup("#accountList .table-row-cell").queryAllAs(javafx.scene.control.TableRow.class).stream()
                .filter(r -> r.getItem() != null && which.test((AccountListEntry) r.getItem())).findFirst()
                .orElseThrow();
    }

    @Test
    void kontenlisteMitZugangAlsGruppenkopfUndSaldoSpalte(FxRobot robot) {
        TableView<AccountListEntry> list = accountList(robot);
        assertThat(list.getColumns()).extracting(TableColumn::getText).containsExactly("Konto", "Saldo", ""); // dritte: Füllspalte
        assertThat(list.getItems()).extracting(AccountListEntry::label).containsExactly("Testbank", "Girokonto");
        assertThat(list.getSelectionModel().getSelectedItem().account()).isEqualTo(GIRO);

        javafx.scene.control.TableRow<?> access = listRow(robot, AccountListEntry::isAccess);
        List<javafx.scene.Node> accessCells = access.getChildrenUnmodifiable();
        assertThat(access.getStyleClass()).contains(AccountListRow.ACCESS_STYLE);
        // Gruppenkopf über beide Spalten: erste Zelle so breit wie die Zeile, die zweite ausgeblendet
        assertThat(accessCells.getFirst().getLayoutBounds().getWidth())
                .isCloseTo(access.getWidth() - accessCells.getFirst().getLayoutX(), org.assertj.core.data.Offset.offset(1.0));
        assertThat(accessCells.get(1).isVisible()).isFalse();

        javafx.scene.control.TableRow<?> giro = listRow(robot, e -> !e.isAccess());
        assertThat(giro.getStyleClass()).doesNotContain(AccountListRow.ACCESS_STYLE);
        assertThat(giro.getChildrenUnmodifiable().get(1).isVisible()).isTrue();
        assertThat(((javafx.scene.control.Labeled) giro.getChildrenUnmodifiable().get(1)).getText())
                .isEqualTo("2.246,50 €");
    }

    @Test
    void zugangWaehlenLaedtKeinKontoAberGiltFuerDenAbruf(FxRobot robot) {
        TableView<AccountListEntry> list = accountList(robot);
        org.mockito.Mockito.clearInvocations(bookingQueryService);

        robot.interact(() -> list.getSelectionModel().select(0));

        verify(bookingQueryService, never()).bookings(anyLong());
        assertThat(robot.lookup("#accountTitle").queryAs(Label.class).getText()).isEqualTo("Girokonto");
    }

    @Test
    void kontextmenueDerKontenlisteWieImBereichKonten(FxRobot robot) {
        java.util.List<Long> orders = new java.util.ArrayList<>();
        java.util.List<Long> statements = new java.util.ArrayList<>();
        controller.setOnOpenOrders(orders::add);
        controller.setOnOpenStatements(statements::add);

        assertThat(listRow(robot, AccountListEntry::isAccess).getContextMenu()).isNull();
        javafx.scene.control.ContextMenu menu = listRow(robot, e -> !e.isAccess()).getContextMenu();
        assertThat(menu).isNotNull();
        assertThat(menu.getItems()).extracting(javafx.scene.control.MenuItem::getText).containsExactly(
                "Gesamte Umsatzhistorie neu abrufen …", "Daueraufträge anzeigen", "Kontoauszüge anzeigen");

        robot.interact(() -> menu.getItems().forEach(javafx.scene.control.MenuItem::fire));

        verify(actions).refetchHistory(org.mockito.ArgumentMatchers.any(), org.mockito.ArgumentMatchers.eq(GIRO),
                org.mockito.ArgumentMatchers.any());
        assertThat(orders).containsExactly(7L);
        assertThat(statements).containsExactly(7L);
    }
}
