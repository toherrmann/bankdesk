package de.bankdesk.ui;

import de.bankdesk.service.BankAccessForm;
import de.bankdesk.service.BankAccessService;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.util.WaitForAsyncUtils;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

@ExtendWith(ApplicationExtension.class)
class EditDialogControllerTest {

    private final BankAccessService service = mock(BankAccessService.class);
    private EditDialogController controller;
    private Stage stage;

    @Start
    void start(Stage stage) {
        this.stage = stage;
        controller = FxTestSupport.show(stage, "/fxml/edit-dialog.fxml", new EditDialogController(service));
        controller.init(null);
    }

    @Test
    void zeigtFehlerDesServicesUndBleibtOffen(FxRobot robot) {
        when(service.validate(any())).thenReturn(List.of("Bitte einen Namen eingeben."));

        robot.clickOn("#saveButton");

        Label error = robot.lookup("#errorLabel").queryAs(Label.class);
        assertThat(error.isVisible()).isTrue();
        assertThat(error.getText()).isEqualTo("Bitte einen Namen eingeben.");
        assertThat(controller.getResult()).isEmpty();
        assertThat(stage.isShowing()).isTrue();
    }

    @Test
    void liefertEingabenAlsFormular(FxRobot robot) {
        when(service.validate(any())).thenReturn(List.of());

        robot.clickOn("#nameField").write("Testbank");
        robot.clickOn("#bankCodeField").write("12345678");
        robot.clickOn("#userIdField").write("kunde");
        robot.clickOn("#fintsUrlField").write("https://fints.example.invalid");
        robot.clickOn("#saveButton");
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(controller.getResult()).contains(
                new BankAccessForm("Testbank", "12345678", "kunde", "https://fints.example.invalid"));
        assertThat(stage.isShowing()).isFalse();
    }
}
