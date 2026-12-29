package de.bankdesk.ui;

import de.bankdesk.service.ChartImportResult;
import de.bankdesk.service.ChartOfAccountsCsv;
import de.bankdesk.service.ChartOfAccountsService;
import de.bankdesk.service.ChartOfAccountsView;
import de.bankdesk.service.ValidationException;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@ExtendWith(ApplicationExtension.class)
class ChartImportDialogControllerTest {

    private static final ChartOfAccountsView SKR03 = new ChartOfAccountsView(5L, "SKR03", 2);
    private static final ChartOfAccountsView PRIVAT = new ChartOfAccountsView(6L, "Privat", 0);
    private static final List<ChartOfAccountsCsv.Entry> ENTRIES = List.of(
            new ChartOfAccountsCsv.Entry("1200", "Bank"), new ChartOfAccountsCsv.Entry("4210", "Miete"));
    private static final ChartOfAccountsCsv.ParseResult VALID = new ChartOfAccountsCsv.ParseResult(ENTRIES, List.of());

    private final ChartOfAccountsService service = mock(ChartOfAccountsService.class);
    private ChartImportDialogController controller;

    @Start
    void start(Stage stage) {
        controller = FxTestSupport.show(stage, "/fxml/chart-import-dialog.fxml", new ChartImportDialogController(service));
    }

    private void init(FxRobot robot, ChartOfAccountsCsv.ParseResult parsed, ChartOfAccountsView selected) {
        robot.interact(() -> controller.init("SKR04 Kontenrahmen.CSV", parsed, List.of(PRIVAT, SKR03), selected));
    }

    @Test
    void neuerPlanMitVorgeschlagenemNamen(FxRobot robot) {
        init(robot, VALID, SKR03);
        when(service.importLedgerAccounts(isNull(), eq("SKR04 Kontenrahmen"), eq(ENTRIES)))
                .thenReturn(new ChartImportResult(9L, "SKR04 Kontenrahmen", 2, 0));

        assertThat(robot.lookup("#summaryLabel").queryAs(Label.class).getText()).isEqualTo("2 Sachkonten gelesen");
        assertThat(robot.lookup("#chartPreviewTable").queryAs(TableView.class).getItems()).hasSize(2);
        assertThat(robot.lookup("#nameField").queryAs(TextField.class).getText()).isEqualTo("SKR04 Kontenrahmen");
        robot.clickOn("#importButton");

        assertThat(controller.getResult()).contains(new ChartImportResult(9L, "SKR04 Kontenrahmen", 2, 0));
    }

    @Test
    void inVorhandenenPlanVorbelegtMitDemGewaehlten(FxRobot robot) {
        init(robot, VALID, SKR03);
        when(service.importLedgerAccounts(eq(5L), isNull(), eq(ENTRIES)))
                .thenReturn(new ChartImportResult(5L, "SKR03", 1, 1));

        robot.interact(() -> robot.lookup("#existingChartRadio").queryAs(RadioButton.class).setSelected(true));
        robot.clickOn("#importButton");

        assertThat(controller.getResult()).contains(new ChartImportResult(5L, "SKR03", 1, 1));
    }

    @Test
    void vergebenerNameBleibtImDialog(FxRobot robot) {
        init(robot, VALID, null);
        when(service.importLedgerAccounts(isNull(), any(), any()))
                .thenThrow(new ValidationException(List.of("Es gibt schon einen Kontenplan „SKR03“.")));
        robot.interact(() -> robot.lookup("#nameField").queryAs(TextField.class).setText("skr03"));

        robot.clickOn("#importButton");

        assertThat(robot.lookup("#errorLabel").queryAs(Label.class).getText()).contains("SKR03");
        assertThat(controller.getResult()).isEmpty();
    }

    @Test
    void fehlerhafteDateiZeigtFehlerUndSperrtDenImport(FxRobot robot) {
        init(robot, new ChartOfAccountsCsv.ParseResult(List.of(),
                List.of("Zeile 3: Die Kontonummer „120“ muss aus genau 4 Ziffern bestehen.",
                        "Zeile 5: Die Kontobezeichnung fehlt.")), null);

        assertThat(robot.lookup("#summaryLabel").queryAs(Label.class).getText()).isEqualTo("2 Fehler");
        assertThat(robot.lookup("#errorList").queryAs(ListView.class).getItems()).hasSize(2);
        assertThat(robot.lookup("#importButton").queryAs(Button.class).isDisabled()).isTrue();
        verify(service, never()).importLedgerAccounts(anyLong(), any(), any());
    }
}
