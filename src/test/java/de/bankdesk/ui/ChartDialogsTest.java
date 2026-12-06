package de.bankdesk.ui;

import de.bankdesk.service.ChartOfAccountsService;
import de.bankdesk.service.ChartOfAccountsView;
import de.bankdesk.service.LedgerAccountView;
import de.bankdesk.service.ValidationException;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

/** Dialoge "Kontenplan" und "Sachkonto": speichern selbst, Fehler bleiben im Dialog. */
@ExtendWith(ApplicationExtension.class)
class ChartDialogsTest {

    private static final ChartOfAccountsView SKR03 = new ChartOfAccountsView(5L, "SKR03", 1);

    private final ChartOfAccountsService service = mock(ChartOfAccountsService.class);

    private <C> C open(FxRobot robot, String fxml, Object controller) {
        Object[] result = new Object[1];
        robot.interact(() -> result[0] = FxTestSupport.show(new Stage(), fxml, controller));
        @SuppressWarnings("unchecked")
        C typed = (C) result[0];
        return typed;
    }

    @Test
    void kontenplanFehlerBleibtImDialogDannSpeichern(FxRobot robot) {
        ChartDialogController controller = open(robot, "/fxml/chart-dialog.fxml", new ChartDialogController(service));
        robot.interact(() -> controller.init(SKR03));
        when(service.saveChart(5L, "skr04")).thenThrow(new ValidationException(List.of("Es gibt schon einen Kontenplan „SKR04“.")));
        when(service.saveChart(5L, "SKR 03")).thenReturn(5L);

        TextField name = robot.lookup("#nameField").queryAs(TextField.class);
        assertThat(name.getText()).isEqualTo("SKR03");
        robot.interact(() -> name.setText("skr04"));
        robot.clickOn("Speichern");

        assertThat(robot.lookup("#errorLabel").queryAs(Label.class).getText()).contains("SKR04");
        assertThat(controller.getResult()).isEmpty();

        robot.interact(() -> name.setText("SKR 03"));
        robot.clickOn("Speichern");
        assertThat(controller.getResult()).contains(5L);
    }

    @Test
    void sachkontoBearbeitenUndSpeichern(FxRobot robot) {
        LedgerAccountDialogController controller = open(robot, "/fxml/ledger-account-dialog.fxml",
                new LedgerAccountDialogController(service));
        robot.interact(() -> controller.init(SKR03, new LedgerAccountView(51L, "4210", "Miete")));
        when(service.saveLedgerAccount(5L, 51L, "4210", "Miete (Raumkosten)")).thenReturn(51L);

        assertThat(robot.lookup("#chartLabel").queryAs(Label.class).getText()).isEqualTo("Kontenplan SKR03");
        TextField name = robot.lookup("#nameField").queryAs(TextField.class);
        robot.interact(() -> name.setText("Miete (Raumkosten)"));
        robot.clickOn("Speichern");

        assertThat(controller.getResult()).contains(51L);
    }
}
