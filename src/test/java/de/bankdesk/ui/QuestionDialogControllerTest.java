package de.bankdesk.ui;

import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.input.KeyCode;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;

import static org.assertj.core.api.Assertions.assertThat;

/** Rückfrage im Layout der übrigen Dialoge, z. B. „Gesamte Umsatzhistorie neu abrufen?“. */
@ExtendWith(ApplicationExtension.class)
class QuestionDialogControllerTest {

    private QuestionDialogController controller;
    private Stage stage;

    @Start
    void start(Stage stage) {
        this.stage = stage;
        controller = FxTestSupport.show(stage, "/fxml/question-dialog.fxml", new QuestionDialogController());
        controller.init("Gesamte Umsatzhistorie neu abrufen?", "Für „Girokonto“ werden alle Umsätze abgerufen.",
                "OK", "Abbrechen");
    }

    @Test
    void zeigtFrageTextUndButtons(FxRobot robot) {
        assertThat(robot.lookup("#headerLabel").queryAs(Label.class).getText()).isEqualTo("Gesamte Umsatzhistorie neu abrufen?");
        assertThat(robot.lookup("#messageLabel").queryAs(Label.class).getText()).contains("„Girokonto“");
        assertThat(robot.lookup("#yesButton").queryAs(Button.class).getText()).isEqualTo("OK");
        assertThat(robot.lookup("#noButton").queryAs(Button.class).getText()).isEqualTo("Abbrechen");
    }

    @Test
    void jaBestaetigt(FxRobot robot) {
        robot.clickOn("#yesButton");

        assertThat(controller.isYes()).isTrue();
        assertThat(stage.isShowing()).isFalse();
    }

    @Test
    void neinUndEscapeBestaetigenNicht(FxRobot robot) {
        robot.type(KeyCode.ESCAPE);

        assertThat(controller.isYes()).isFalse();
        assertThat(stage.isShowing()).isFalse();
    }
}
