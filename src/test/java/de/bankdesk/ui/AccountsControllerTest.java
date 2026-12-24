package de.bankdesk.ui;

import de.bankdesk.domain.BankAccess;
import de.bankdesk.service.AccountService;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.BankAccessService;
import de.bankdesk.service.ChartOfAccountsService;
import de.bankdesk.service.ChartOfAccountsView;
import de.bankdesk.service.LedgerAccountService;
import de.bankdesk.service.LedgerAccountSuggestion;
import de.bankdesk.ui.AccountsController.ChartChoice;
import de.bankdesk.ui.AccountsController.AccessChoice;
import javafx.beans.property.ReadOnlyBooleanWrapper;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TablePosition;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.input.Clipboard;
import javafx.scene.input.KeyCode;
import javafx.scene.paint.Color;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;
import static org.mockito.Mockito.verify;

@ExtendWith(ApplicationExtension.class)
class AccountsControllerTest {

    private static final AccountView GIRO = account(7L, 1L, "Testbank", "Girokonto", "DE40123456780000123456",
            "2246.50", LocalDateTime.of(2026, 11, 20, 9, 30));
    private static final AccountView TAGESGELD = account(8L, 1L, "Testbank", "Tagesgeld", "DE89370400440532013000",
            "-12.00", null);
    private static final AccountView DEPOT = account(9L, 2L, "Zweitbank", "Depotkonto", "DE02120300000000202051",
            "500.00", null);

    private final BankAccessService accessService = mock(BankAccessService.class);
    private final AccountService accountService = mock(AccountService.class);
    private final ChartOfAccountsService chartService = mock(ChartOfAccountsService.class);
    private final LedgerAccountService ledgerAccountService = mock(LedgerAccountService.class);
    private final BankActions actions = mock(BankActions.class);
    private final StatusInfo statusInfo = new StatusInfo();
    private final ReadOnlyBooleanWrapper running = new ReadOnlyBooleanWrapper(false);
    private final AtomicInteger dataChanged = new AtomicInteger();
    private final List<Long> openedAccounts = new ArrayList<>();
    private BankAccess testbank;
    private BankAccess zweitbank;
    private AccountsController controller;
    private Stage stage;

    private static AccountView account(long id, long accessId, String accessName, String name, String iban,
                                       String balance, LocalDateTime timestamp) {
        return new AccountView(id, accessId, accessName, name, "Konto", iban, null, "EUR", "Erika Mustermann",
                new BigDecimal(balance), timestamp, null, null, null);
    }

    private static BankAccess access(long id, String name, String bankCode) {
        BankAccess access = new BankAccess();
        access.setId(id);
        access.setName(name);
        access.setBankCode(bankCode);
        access.setUserId("kunde");
        return access;
    }

    @Start
    void start(Stage stage) {
        this.stage = stage;
        testbank = access(1L, "Testbank", "12345678");
        zweitbank = access(2L, "Zweitbank", "12030000");
        when(accessService.findAll()).thenReturn(List.of(testbank, zweitbank));
        when(accountService.allAccounts()).thenReturn(List.of(GIRO, TAGESGELD, DEPOT));
        when(accountService.accounts(1L)).thenReturn(List.of(GIRO, TAGESGELD));
        when(accountService.accounts(2L)).thenReturn(List.of(DEPOT));
        when(actions.runningProperty()).thenReturn(running.getReadOnlyProperty());
        when(chartService.charts()).thenReturn(List.of(new ChartOfAccountsView(5L, "SKR03", 2)));

        controller = FxTestSupport.show(stage, "/fxml/accounts.fxml",
                new AccountsController(accessService, accountService, chartService, ledgerAccountService, actions,
                        statusInfo));
        controller.setOnOpenAccount(openedAccounts::add);
        controller.setOnDataChanged(dataChanged::incrementAndGet);
    }

    @SuppressWarnings("unchecked")
    private TableView<AccountView> table(FxRobot robot) {
        return robot.lookup("#accountTable").queryAs(TableView.class);
    }

    @SuppressWarnings("unchecked")
    private ComboBox<AccessChoice> accessBox(FxRobot robot) {
        return robot.lookup("#accessBox").queryAs(ComboBox.class);
    }

    private TableColumn<AccountView, ?> accessColumn(FxRobot robot) {
        return table(robot).getColumns().getFirst();
    }

    private Button button(FxRobot robot, String id) {
        return robot.lookup(id).queryAs(Button.class);
    }

    private void filter(FxRobot robot, BankAccess access) {
        ComboBox<AccessChoice> box = accessBox(robot);
        robot.interact(() -> box.getItems().stream()
                .filter(c -> c.access() == access)
                .findFirst()
                .ifPresent(box::setValue));
    }

    private void select(FxRobot robot, AccountView account) {
        robot.interact(() -> table(robot).getSelectionModel().select(account));
    }

    @Test
    void ohneFilterAlleKontenAllerZugaenge(FxRobot robot) {
        assertThat(accessBox(robot).getValue()).isEqualTo(AccessChoice.ALL);
        assertThat(accessBox(robot).getItems()).extracting(AccessChoice::toString)
                .containsExactly("Alle Bank-Zugänge", "Testbank", "Zweitbank");
        assertThat(table(robot).getItems()).containsExactly(GIRO, TAGESGELD, DEPOT);
        assertThat(accessColumn(robot).isVisible()).isTrue();
        assertThat(robot.lookup("#countLabel").queryAs(Label.class).getText()).isEqualTo("3 Konten");
        assertThat(robot.lookup("#totalsLabel").queryAs(Label.class).getText()).isEqualTo("Summe der Salden 2.734,50 €");
        assertThat(robot.lookup("2.246,50 €").tryQuery()).isPresent();
        assertThat(robot.lookup("DE40 1234 5678 0000 1234 56").tryQuery()).isPresent();
        assertThat(robot.lookup("20.11.2026 09:30").tryQuery()).isPresent();
    }

    @Test
    void filterAufZugangUndZurueck(FxRobot robot) {
        filter(robot, testbank);

        assertThat(table(robot).getItems()).containsExactly(GIRO, TAGESGELD);
        assertThat(accessColumn(robot).isVisible()).isFalse();
        assertThat(robot.lookup("#title").queryAs(Label.class).getText()).isEqualTo("Testbank");
        assertThat(robot.lookup("#countLabel").queryAs(Label.class).getText()).isEqualTo("2 Konten");
        assertThat(robot.lookup("#totalsLabel").queryAs(Label.class).getText()).isEqualTo("Summe der Salden 2.234,50 €");

        filter(robot, null);

        assertThat(table(robot).getItems()).containsExactly(GIRO, TAGESGELD, DEPOT);
        assertThat(accessColumn(robot).isVisible()).isTrue();
    }

    @Test
    void ohneFilterAbrufUeberZugangDesMarkiertenKontos(FxRobot robot) {
        assertThat(button(robot, "#refreshButton").isDisabled()).isTrue();
        assertThat(button(robot, "#fetchBookingsButton").isDisabled()).isTrue();
        assertThat(button(robot, "#showBookingsButton").isDisabled()).isTrue();
        assertThat(button(robot, "#transferButton").isDisabled()).isTrue();

        select(robot, DEPOT);
        robot.clickOn("#refreshButton");

        verify(actions).synchronize(same(stage), eq(2L), eq(false), any());
    }

    @Test
    void mitFilterAbrufOhneMarkierung(FxRobot robot) {
        filter(robot, testbank);

        assertThat(button(robot, "#fetchBookingsButton").isDisabled()).isFalse();
        robot.clickOn("#fetchBookingsButton");

        verify(actions).synchronize(same(stage), eq(1L), eq(true), any());
    }

    @Test
    void nachAbrufNeuLadenAuswahlBehaltenUndAenderungMelden(FxRobot robot) {
        select(robot, TAGESGELD);
        AccountView updated = account(8L, 1L, "Testbank", "Tagesgeld", "DE89370400440532013000", "100.00", null);
        when(accountService.allAccounts()).thenReturn(List.of(GIRO, updated, DEPOT));

        robot.clickOn("#refreshButton");
        ArgumentCaptor<Runnable> onFinished = ArgumentCaptor.forClass(Runnable.class);
        verify(actions).synchronize(same(stage), eq(1L), eq(false), onFinished.capture());
        robot.interact(onFinished.getValue());

        assertThat(table(robot).getItems()).containsExactly(GIRO, updated, DEPOT);
        assertThat(table(robot).getSelectionModel().getSelectedItem()).isEqualTo(updated);
        assertThat(robot.lookup("#totalsLabel").queryAs(Label.class).getText()).isEqualTo("Summe der Salden 2.846,50 €");
        assertThat(dataChanged.get()).isEqualTo(1);
    }

    @Test
    void ueberweisungMitMarkiertemKonto(FxRobot robot) {
        select(robot, TAGESGELD);

        robot.clickOn("#transferButton");

        verify(actions).transfer(same(stage), eq(8L), any());
    }

    @Test
    void umsaetzeAnzeigenUndDoppelklickOeffnenKonto(FxRobot robot) {
        select(robot, GIRO);
        robot.clickOn("#showBookingsButton");

        robot.doubleClickOn("Depotkonto");
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(openedAccounts).containsExactly(7L, 9L);
    }

    @Test
    void ibanWirdOhneLeerzeichenKopiert(FxRobot robot) {
        robot.interact(() -> Clipboard.getSystemClipboard().clear());

        robot.clickOn(copyButtonOf(robot, "DE40 1234 5678 0000 1234 56"));
        WaitForAsyncUtils.waitForFxEvents();

        String[] copied = new String[1];
        robot.interact(() -> copied[0] = Clipboard.getSystemClipboard().getString());
        assertThat(copied[0]).isEqualTo("DE40123456780000123456");
        assertThat(statusInfo.getMessage().text()).isEqualTo("IBAN kopiert: DE40 1234 5678 0000 1234 56");
        assertThat(openedAccounts).isEmpty();
    }

    @Test
    void kreditkarteZeigtKartennummerUndKopiertSie(FxRobot robot) {
        // erfundene Kartennummer
        AccountView card = new AccountView(10L, 2L, "Zweitbank", "Business Card", "50", null, null, "EUR", null,
                new BigDecimal("-12.34"), null, null, null, null, java.util.Set.of("HKKKS", "HKKKU"),
                "5400000000001234");
        select(robot, TAGESGELD);
        when(accountService.allAccounts()).thenReturn(List.of(GIRO, TAGESGELD, DEPOT, card));
        robot.clickOn("#refreshButton");
        ArgumentCaptor<Runnable> onFinished = ArgumentCaptor.forClass(Runnable.class);
        verify(actions).synchronize(same(stage), eq(1L), eq(false), onFinished.capture());
        robot.interact(onFinished.getValue());
        robot.interact(() -> Clipboard.getSystemClipboard().clear());

        robot.clickOn(copyButtonOf(robot, "5400 0000 0000 1234"));
        WaitForAsyncUtils.waitForFxEvents();

        String[] copied = new String[1];
        robot.interact(() -> copied[0] = Clipboard.getSystemClipboard().getString());
        assertThat(copied[0]).isEqualTo("5400000000001234");
        assertThat(statusInfo.getMessage().text()).isEqualTo("Kartennummer kopiert: 5400 0000 0000 1234");
    }

    @Test
    void ibanBleibtInMarkierterZeileDunkel(FxRobot robot) {
        Label iban = robot.lookup("DE40 1234 5678 0000 1234 56").queryAs(Label.class);

        robot.clickOn("Girokonto");
        WaitForAsyncUtils.waitForFxEvents();

        // -bd-text aus bankdesk.css, nicht die weiße Schrift markierter Zeilen
        assertThat(table(robot).isFocused()).isTrue();
        assertThat(iban.getTextFill()).isEqualTo(Color.web("#1B2430"));
    }

    @Test
    void doppelklickAufKopierenOeffnetKeinKonto(FxRobot robot) {
        robot.doubleClickOn(copyButtonOf(robot, "DE02 1203 0000 0000 2020 51"));
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(openedAccounts).isEmpty();
    }

    /** Der Kopier-Button in der Zelle mit dieser (formatierten) IBAN. */
    private static Button copyButtonOf(FxRobot robot, String formattedIban) {
        Label label = robot.lookup(formattedIban).queryAs(Label.class);
        return robot.from(label.getParent()).lookup(".copy-button").queryAs(Button.class);
    }

    @Test
    void waehrendBankaufrufGesperrt(FxRobot robot) {
        select(robot, GIRO);
        robot.interact(() -> running.set(true));

        assertThat(button(robot, "#refreshButton").isDisabled()).isTrue();
        assertThat(button(robot, "#fetchBookingsButton").isDisabled()).isTrue();
        assertThat(button(robot, "#transferButton").isDisabled()).isTrue();
        assertThat(button(robot, "#showBookingsButton").isDisabled()).isFalse();

        robot.interact(() -> running.set(false));
        assertThat(button(robot, "#refreshButton").isDisabled()).isFalse();
    }

    @Test
    void reloadSetztFilterZurueckWennZugangGeloescht(FxRobot robot) {
        filter(robot, zweitbank);
        when(accessService.findAll()).thenReturn(List.of(testbank));
        when(accountService.allAccounts()).thenReturn(List.of(GIRO, TAGESGELD));

        robot.interact(controller::reload);

        assertThat(accessBox(robot).getValue()).isEqualTo(AccessChoice.ALL);
        assertThat(table(robot).getItems()).containsExactly(GIRO, TAGESGELD);
    }

    @Test
    void reloadBehaeltFilter(FxRobot robot) {
        filter(robot, testbank);

        robot.interact(controller::reload);

        assertThat(accessBox(robot).getValue().accessId()).isEqualTo(1L);
        assertThat(table(robot).getItems()).containsExactly(GIRO, TAGESGELD);
    }

    @Test
    void showAllSetztFilterAufAlleBankZugaenge(FxRobot robot) {
        filter(robot, testbank);

        robot.interact(controller::showAll);

        assertThat(accessBox(robot).getValue().access()).isNull();
        assertThat(table(robot).getItems()).containsExactly(GIRO, TAGESGELD, DEPOT);
        assertThat(robot.lookup("#title").queryAs(Label.class).getText()).isEqualTo("Alle Bank-Zugänge");
    }

    @Test
    void showAccessSetztFilter(FxRobot robot) {
        robot.interact(() -> controller.showAccess(2L));

        assertThat(accessBox(robot).getValue().accessId()).isEqualTo(2L);
        assertThat(table(robot).getItems()).containsExactly(DEPOT);
        assertThat(robot.lookup("#title").queryAs(Label.class).getText()).isEqualTo("Zweitbank");
    }

    @Test
    void kontenplanSpalteBietetAllePlaeneUndOrdnetZu(FxRobot robot) {
        @SuppressWarnings("unchecked")
        TableColumn<AccountView, ChartChoice> column = (TableColumn<AccountView, ChartChoice>) table(robot).getColumns()
                .stream().filter(c -> "Kontenplan".equals(c.getText())).findFirst().orElseThrow();
        assertThat(column.isEditable()).isTrue();
        assertThat(column.getCellData(GIRO)).isEqualTo(ChartChoice.NONE);
        assertThat(table(robot).getColumns()).filteredOn(TableColumn::isEditable).extracting(TableColumn::getText)
                .containsExactly("Kontenplan", "Sachkonto");
        int before = dataChanged.get();

        robot.interact(() -> column.getOnEditCommit().handle(new TableColumn.CellEditEvent<>(table(robot),
                new TablePosition<>(table(robot), 0, column), TableColumn.editCommitEvent(),
                new ChartChoice(5L, "SKR03"))));

        verify(chartService).assignChart(7L, 5L);
        assertThat(dataChanged.get()).isEqualTo(before + 1);

        robot.interact(() -> column.getOnEditCommit().handle(new TableColumn.CellEditEvent<>(table(robot),
                new TablePosition<>(table(robot), 0, column), TableColumn.editCommitEvent(), ChartChoice.NONE)));
        verify(chartService).assignChart(7L, null);
    }

    @Test
    @SuppressWarnings("unchecked")
    void sachkontoSpalteZeigtBezeichnungUndOrdnetZu(FxRobot robot) {
        AccountView withLedger = new AccountView(7L, 1L, "Testbank", "Girokonto", "Konto",
                "DE40123456780000123456", null, "EUR", "Erika Mustermann", new BigDecimal("1.00"), null, null,
                5L, "SKR04", null, null, "1800", "Bank");
        when(accountService.allAccounts()).thenReturn(List.of(withLedger));
        robot.interact(controller::reload);
        TableColumn<AccountView, String> column = (TableColumn<AccountView, String>) table(robot).getColumns()
                .stream().filter(c -> "Sachkonto".equals(c.getText())).findFirst().orElseThrow();

        assertThat(robot.lookup("1800 Bank").tryQuery()).isPresent();

        robot.interact(() -> column.getOnEditCommit().handle(new TableColumn.CellEditEvent<>(table(robot),
                new TablePosition<>(table(robot), 0, column), TableColumn.editCommitEvent(), "1810")));
        verify(chartService).assignLedgerAccount(7L, "1810");
    }

    @Test
    @SuppressWarnings("unchecked")
    void sachkontoPerBezeichnungSuchenEscapeLaesstDieEingabeOffen(FxRobot robot) {
        when(ledgerAccountService.search(null, "Bank")).thenReturn(
                List.of(new LedgerAccountSuggestion("1800", "Bank", null)));
        TableColumn<AccountView, String> column = (TableColumn<AccountView, String>) table(robot).getColumns()
                .stream().filter(c -> "Sachkonto".equals(c.getText())).findFirst().orElseThrow();
        robot.interact(() -> table(robot).edit(0, column));
        WaitForAsyncUtils.waitForFxEvents();
        TextField editor = robot.lookup(".table-cell .text-field").queryAs(TextField.class);

        robot.interact(() -> editor.setText("Bank"));
        WaitForAsyncUtils.waitForFxEvents();
        assertThat(LedgerAccountSuggest.isShowing(editor)).isTrue();
        FxTestSupport.key(robot, editor, KeyCode.ESCAPE);
        assertThat(LedgerAccountSuggest.isShowing(editor)).isFalse();
        assertThat(table(robot).getEditingCell()).isNotNull();

        robot.interact(() -> editor.setText("Ban"));
        robot.interact(() -> editor.setText("Bank"));
        WaitForAsyncUtils.waitForFxEvents();
        FxTestSupport.key(robot, editor, KeyCode.ENTER);
        assertThat(editor.getText()).isEqualTo("1800");
        FxTestSupport.key(robot, editor, KeyCode.ENTER);
        verify(chartService).assignLedgerAccount(7L, "1800");
    }

    @Test
    void ungueltigesSachkontoErscheintInDerStatusleiste(FxRobot robot) {
        when(chartService.assignLedgerAccount(7L, "18x")).thenThrow(new de.bankdesk.service.ValidationException(
                List.of("Die Kontonummer darf nur aus Ziffern bestehen (höchstens 10).")));
        @SuppressWarnings("unchecked")
        TableColumn<AccountView, String> column = (TableColumn<AccountView, String>) table(robot).getColumns()
                .stream().filter(c -> "Sachkonto".equals(c.getText())).findFirst().orElseThrow();

        robot.interact(() -> column.getOnEditCommit().handle(new TableColumn.CellEditEvent<>(table(robot),
                new TablePosition<>(table(robot), 0, column), TableColumn.editCommitEvent(), "18x")));

        assertThat(statusInfo.getMessage().warning()).isTrue();
        assertThat(statusInfo.getMessage().text()).contains("nur aus Ziffern");
    }

    @Test
    void zugeordneterPlanWirdAngezeigt(FxRobot robot) {
        AccountView withChart = new AccountView(10L, 1L, "Testbank", "Geschäftskonto", "Konto",
                "DE40123456780000123456", null, "EUR", "Erika Mustermann", new BigDecimal("1.00"), null, null,
                5L, "SKR03");
        when(accountService.allAccounts()).thenReturn(List.of(withChart));
        robot.interact(controller::reload);

        assertThat(robot.lookup("SKR03").tryQuery()).isPresent();
    }

    @Test
    void kontenrundrufRuftAlleZugaengeAbUndLaedtDanachNeu(FxRobot robot) {
        robot.clickOn("#roundCallButton");

        ArgumentCaptor<Runnable> onFinished = ArgumentCaptor.forClass(Runnable.class);
        verify(actions).synchronizeAll(any(), onFinished.capture());
        int before = dataChanged.get();
        robot.interact(onFinished.getValue());
        assertThat(dataChanged.get()).isEqualTo(before + 1);
    }

    @Test
    void kontenrundrufGesperrtWaehrendEinesBankaufrufs(FxRobot robot) {
        robot.interact(() -> running.set(true));

        assertThat(button(robot, "#roundCallButton").isDisabled()).isTrue();
    }

    @Test
    void kontextmenueHoltDieUmsatzhistorieNeu(FxRobot robot) {
        TableView<AccountView> table = robot.lookup("#accountTable").queryAs(TableView.class);
        AccountView first = table.getItems().getFirst();
        javafx.scene.Node row = robot.lookup(".table-row-cell").queryAll().stream()
                .filter(n -> n instanceof javafx.scene.control.TableRow<?> r && r.getItem() == first)
                .findFirst().orElseThrow();

        robot.rightClickOn(row);
        robot.clickOn("Gesamte Umsatzhistorie neu abrufen …");

        verify(actions).refetchHistory(any(), org.mockito.ArgumentMatchers.same(first), any());
    }

    @Test
    void untertitelNenntBeiPsd2DieBankStattBenutzerkennung() {
        assertThat(AccountsController.accessSubtitle(access(1L, "Testbank", "12345678")))
                .isEqualTo("BLZ 123 456 78 · Benutzerkennung kunde");
        BankAccess psd2 = new BankAccess();
        psd2.setAccessType(de.bankdesk.domain.AccessType.PSD2);
        psd2.setPsd2AspspName("PayPal");
        assertThat(AccountsController.accessSubtitle(psd2)).isEqualTo("PSD2 über Enable Banking · PayPal");
    }

    @Test
    void kopierhinweisJeNachKennung() {
        assertThat(AccountsController.copiedLabel("DE89370400440532013000")).isEqualTo("IBAN kopiert");
        assertThat(AccountsController.copiedLabel("4111111111111111")).isEqualTo("Kartennummer kopiert");
        assertThat(AccountsController.copiedLabel("erika@example.org")).isEqualTo("Kennung kopiert");
    }
}
