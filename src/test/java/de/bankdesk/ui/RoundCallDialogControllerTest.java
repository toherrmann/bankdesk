package de.bankdesk.ui;

import de.bankdesk.service.SyncSummary;
import de.bankdesk.service.SyncSummary.AccountResult;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.TableView;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import java.math.BigDecimal;
import java.util.List;

import static de.bankdesk.TestData.IBAN_GIRO;
import static org.assertj.core.api.Assertions.assertThat;

/** Testdaten sind erfunden. */
@ExtendWith(ApplicationExtension.class)
class RoundCallDialogControllerTest {

    private RoundCallDialogController controller;
    private Stage stage;

    @Start
    void start(Stage stage) {
        this.stage = stage;
        controller = FxTestSupport.show(stage, "/fxml/roundcall-dialog.fxml", new RoundCallDialogController());
    }

    private static RoundCallReport.AccessOutcome testbank(List<String> warnings) {
        return RoundCallReport.AccessOutcome.success("Testbank", new SyncSummary(1, 0, 2, warnings,
                List.of(new AccountResult(IBAN_GIRO, "Girokonto", false, new BigDecimal("2246.50"), "EUR", 2, 0))));
    }

    @Test
    void zeigtErgebnisJeKontoUndFehler(FxRobot robot) {
        RoundCallReport report = new RoundCallReport(List.of(testbank(List.of()),
                RoundCallReport.AccessOutcome.failed("Zweitbank", "Bank nicht erreichbar")));

        robot.interact(() -> controller.init(report));

        assertThat(robot.lookup("#headlineLabel").queryAs(Label.class).getText())
                .isEqualTo("1 von 2 Bank-Zugängen abgerufen: 1 Konto, 2 neue Umsätze.");
        @SuppressWarnings("unchecked")
        TableView<RoundCallReport.Row> table = robot.lookup("#resultTable").queryAs(TableView.class);
        assertThat(table.getItems()).extracting(RoundCallReport.Row::access, RoundCallReport.Row::result)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Testbank", "Abgerufen"),
                        org.assertj.core.groups.Tuple.tuple("Zweitbank", "Fehlgeschlagen"));
        WaitForAsyncUtils.waitForFxEvents();
        assertThat(robot.lookup(".roundcall-problem").queryAll()).hasSize(1);
        assertThat(robot.lookup("2.246,50 €").tryQuery()).isPresent();
        assertThat(robot.lookup("#messageBox").query().isVisible()).isTrue();
        @SuppressWarnings("unchecked")
        ListView<String> messages = robot.lookup("#messageList").queryAs(ListView.class);
        assertThat(messages.getItems()).containsExactly("„Zweitbank“: fehlgeschlagen – Bank nicht erreichbar");
    }

    @Test
    void ohneFehlerUndHinweiseKeineMeldungsliste(FxRobot robot) {
        robot.interact(() -> controller.init(new RoundCallReport(List.of(testbank(List.of())))));

        assertThat(robot.lookup("#messageBox").query().isVisible()).isFalse();
        assertThat(robot.lookup("#messageBox").query().isManaged()).isFalse();
    }

    @Test
    void schliessenSchliesstDenDialog(FxRobot robot) {
        robot.interact(() -> controller.init(new RoundCallReport(List.of(testbank(List.of())))));

        robot.clickOn("#closeButton");

        assertThat(stage.isShowing()).isFalse();
    }
}
