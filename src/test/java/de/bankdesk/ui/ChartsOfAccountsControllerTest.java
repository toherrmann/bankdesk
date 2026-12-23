package de.bankdesk.ui;

import de.bankdesk.service.ChartImportResult;
import de.bankdesk.service.ChartOfAccountsCsv;
import de.bankdesk.service.ChartOfAccountsService;
import de.bankdesk.service.ChartOfAccountsView;
import de.bankdesk.service.LedgerAccountView;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicInteger;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(ApplicationExtension.class)
class ChartsOfAccountsControllerTest {

    private static final ChartOfAccountsView SKR03 = new ChartOfAccountsView(5L, "SKR03", 2);
    private static final ChartOfAccountsView PRIVAT = new ChartOfAccountsView(6L, "Privat", 0);
    private static final LedgerAccountView BANK = new LedgerAccountView(50L, "1200", "Bank");
    private static final LedgerAccountView MIETE = new LedgerAccountView(51L, "4210", "Miete");

    private final ChartOfAccountsService service = mock(ChartOfAccountsService.class);
    private final DialogService dialogs = mock(DialogService.class);
    private final StatusInfo statusInfo = new StatusInfo();
    private final AtomicInteger dataChanged = new AtomicInteger();
    private ChartsOfAccountsController controller;

    @Start
    void start(Stage stage) {
        when(service.charts()).thenReturn(List.of(PRIVAT, SKR03));
        when(service.ledgerAccounts(5L)).thenReturn(List.of(BANK, MIETE));
        controller = FxTestSupport.show(stage, "/fxml/chartsofaccounts.fxml",
                new ChartsOfAccountsController(service, dialogs, statusInfo));
        controller.setOnDataChanged(dataChanged::incrementAndGet);
    }

    @SuppressWarnings("unchecked")
    private TableView<ChartOfAccountsView> charts(FxRobot robot) {
        return robot.lookup("#chartTable").queryAs(TableView.class);
    }

    @SuppressWarnings("unchecked")
    private TableView<LedgerAccountView> ledgers(FxRobot robot) {
        return robot.lookup("#ledgerTable").queryAs(TableView.class);
    }

    private boolean disabled(FxRobot robot, String id) {
        return robot.lookup(id).queryAs(Button.class).isDisabled();
    }

    private void selectSkr03(FxRobot robot) {
        robot.interact(() -> charts(robot).getSelectionModel().select(SKR03));
    }

    @Test
    void zeigtPlaeneUndNachAuswahlDieSachkonten(FxRobot robot) {
        assertThat(charts(robot).getItems()).containsExactly(PRIVAT, SKR03);
        assertThat(robot.lookup("#countLabel").queryAs(Label.class).getText()).isEqualTo("2 Kontenpläne");
        assertThat(ledgers(robot).getItems()).isEmpty();
        assertThat(disabled(robot, "#renameChartButton")).isTrue();
        assertThat(disabled(robot, "#newLedgerButton")).isTrue();

        selectSkr03(robot);

        assertThat(ledgers(robot).getItems()).containsExactly(BANK, MIETE);
        assertThat(robot.lookup("#chartTitle").queryAs(Label.class).getText()).isEqualTo("SKR03");
        assertThat(disabled(robot, "#renameChartButton")).isFalse();
        assertThat(disabled(robot, "#newLedgerButton")).isFalse();
        assertThat(disabled(robot, "#editLedgerButton")).isTrue();

        robot.interact(() -> ledgers(robot).getSelectionModel().select(MIETE));
        assertThat(disabled(robot, "#editLedgerButton")).isFalse();
        assertThat(disabled(robot, "#deleteLedgerButton")).isFalse();
    }

    private SearchField search(FxRobot robot) {
        return robot.lookup("#ledgerSearch").queryAs(SearchField.class);
    }

    private String subtitle(FxRobot robot) {
        return robot.lookup("#chartSubtitle").queryAs(Label.class).getText();
    }

    @Test
    void suchfeldFiltertAbZweiZeichenUndXSetztZurueck(FxRobot robot) {
        selectSkr03(robot);
        SearchField search = search(robot);
        assertThat(search.getClearButton().isVisible()).isFalse();

        robot.interact(() -> search.setText("m"));
        assertThat(ledgers(robot).getItems()).containsExactly(BANK, MIETE);
        assertThat(search.getClearButton().isVisible()).isTrue();

        robot.interact(() -> search.setText("mi"));
        assertThat(ledgers(robot).getItems()).containsExactly(MIETE);
        assertThat(subtitle(robot)).isEqualTo("1 von 2 Sachkonten");

        robot.interact(() -> search.setText("12"));
        assertThat(ledgers(robot).getItems()).containsExactly(BANK);

        robot.interact(() -> search.setText("xyz"));
        assertThat(ledgers(robot).getItems()).isEmpty();
        assertThat(robot.lookup("#ledgerPlaceholder").queryAs(Label.class).getText())
                .isEqualTo("Kein Sachkonto passt zu „xyz“.");

        robot.clickOn(search.getClearButton());
        assertThat(search.getText()).isEmpty();
        assertThat(search.getClearButton().isVisible()).isFalse();
        assertThat(ledgers(robot).getItems()).containsExactly(BANK, MIETE);
        assertThat(subtitle(robot)).isEqualTo("2 Sachkonten");
    }

    @Test
    void sucheGiltAuchNachWechselDesPlans(FxRobot robot) {
        robot.interact(() -> search(robot).setText("bank"));
        selectSkr03(robot);

        assertThat(ledgers(robot).getItems()).containsExactly(BANK);
        assertThat(subtitle(robot)).isEqualTo("1 von 2 Sachkonten");
    }

    @Test
    void escapeImSuchfeldLoeschtDieEingabe(FxRobot robot) {
        selectSkr03(robot);
        SearchField search = search(robot);
        robot.interact(() -> search.setText("miete"));

        FxTestSupport.key(robot, search.getTextField(), javafx.scene.input.KeyCode.ESCAPE);

        assertThat(search.getText()).isEmpty();
        assertThat(ledgers(robot).getItems()).containsExactly(BANK, MIETE);
    }

    @Test
    void neuesSachkontoAusserhalbDerSucheSetztSieZurueck(FxRobot robot) {
        selectSkr03(robot);
        robot.interact(() -> search(robot).setText("miete"));
        LedgerAccountView kasse = new LedgerAccountView(52L, "1000", "Kasse");
        when(dialogs.editLedgerAccount(any(), eq(SKR03), isNull())).thenReturn(Optional.of(52L));
        when(service.charts()).thenReturn(List.of(PRIVAT, new ChartOfAccountsView(5L, "SKR03", 3)));
        when(service.ledgerAccounts(5L)).thenReturn(List.of(kasse, BANK, MIETE));

        robot.clickOn("#newLedgerButton");

        assertThat(search(robot).getText()).isEmpty();
        assertThat(ledgers(robot).getSelectionModel().getSelectedItem()).isEqualTo(kasse);
    }

    @Test
    void neuerPlanWirdNachDemDialogAusgewaehlt(FxRobot robot) {
        ChartOfAccountsView skr04 = new ChartOfAccountsView(7L, "SKR04", 0);
        when(dialogs.editChart(any(), isNull())).thenReturn(Optional.of(7L));
        when(service.charts()).thenReturn(List.of(PRIVAT, SKR03, skr04));

        robot.clickOn("Neuer Kontenplan …");

        assertThat(charts(robot).getSelectionModel().getSelectedItem()).isEqualTo(skr04);
        assertThat(dataChanged.get()).isEqualTo(1);
    }

    @Test
    void abgebrochenerDialogAendertNichts(FxRobot robot) {
        selectSkr03(robot);
        when(dialogs.editLedgerAccount(any(), eq(SKR03), isNull())).thenReturn(Optional.empty());

        robot.clickOn("#newLedgerButton");

        assertThat(dataChanged.get()).isZero();
    }

    @Test
    void planLoeschenNurNachBestaetigung(FxRobot robot) {
        selectSkr03(robot);
        when(dialogs.confirm(any(), anyString(), anyString(), anyString())).thenReturn(false);

        robot.clickOn("#deleteChartButton");
        verify(service, never()).deleteChart(5L);

        when(dialogs.confirm(any(), anyString(), anyString(), anyString())).thenReturn(true);
        when(service.charts()).thenReturn(List.of(PRIVAT));
        robot.clickOn("#deleteChartButton");

        verify(service).deleteChart(5L);
        verify(dialogs, org.mockito.Mockito.times(2)).confirm(any(), eq("Kontenplan löschen"), anyString(),
                org.mockito.ArgumentMatchers.contains("2 Sachkonten"));
        assertThat(charts(robot).getItems()).containsExactly(PRIVAT);
        assertThat(ledgers(robot).getItems()).isEmpty();
        assertThat(dataChanged.get()).isEqualTo(1);
    }

    @Test
    void sachkontoLoeschen(FxRobot robot) {
        selectSkr03(robot);
        robot.interact(() -> ledgers(robot).getSelectionModel().select(BANK));
        when(dialogs.confirm(any(), anyString(), anyString(), anyString())).thenReturn(true);

        robot.clickOn("#deleteLedgerButton");

        verify(service).deleteLedgerAccount(50L);
        assertThat(charts(robot).getSelectionModel().getSelectedItem()).isEqualTo(SKR03);
    }

    @Test
    void importOeffnetDenDialogUndWaehltDenImportiertenPlan(FxRobot robot) {
        java.nio.file.Path file = java.nio.file.Path.of("skr04.csv");
        ChartOfAccountsCsv.ParseResult parsed = new ChartOfAccountsCsv.ParseResult(
                List.of(new ChartOfAccountsCsv.Entry("1800", "Bank")), List.of());
        ChartOfAccountsView skr04 = new ChartOfAccountsView(7L, "skr04", 1);
        when(service.readCsv(file)).thenReturn(parsed);
        selectSkr03(robot);
        when(dialogs.importChart(any(), eq("skr04.csv"), eq(parsed), eq(List.of(PRIVAT, SKR03)), eq(SKR03)))
                .thenReturn(Optional.of(new ChartImportResult(7L, "skr04", 1, 0)));
        when(service.charts()).thenReturn(List.of(PRIVAT, SKR03, skr04));

        robot.interact(() -> controller.importFile(file));

        assertThat(charts(robot).getSelectionModel().getSelectedItem()).isEqualTo(skr04);
        assertThat(dataChanged.get()).isEqualTo(1);
        assertThat(statusInfo.getMessage().text()).contains("Import abgeschlossen", "„skr04“", "1 Sachkonten neu");
    }

    @Test
    void abgebrochenerImportAendertNichts(FxRobot robot) {
        java.nio.file.Path file = java.nio.file.Path.of("fehler.csv");
        when(service.readCsv(file)).thenReturn(new ChartOfAccountsCsv.ParseResult(List.of(), List.of("Zeile 2: …")));
        when(dialogs.importChart(any(), any(), any(), any(), any())).thenReturn(Optional.empty());

        robot.interact(() -> controller.importFile(file));

        verify(dialogs).importChart(any(), eq("fehler.csv"), any(), any(), isNull());
        assertThat(dataChanged.get()).isZero();
    }
}
