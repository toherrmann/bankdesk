package de.bankdesk.ui;

import de.bankdesk.bank.TanContext;
import javafx.scene.Node;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;

import static org.assertj.core.api.Assertions.assertThat;

/** Freigabe in der App (Feature 39): Aufbau wie der TAN-Dialog, Verfahren nur einmal. */
@ExtendWith(ApplicationExtension.class)
class DecoupledDialogControllerTest {

    private DecoupledDialogController controller;
    private Stage stage;

    @Start
    void start(Stage stage) {
        this.stage = stage;
        controller = FxTestSupport.show(stage, "/fxml/decoupled-dialog.fxml", new DecoupledDialogController());
        TanTarget target = TanTarget.of(new TanContext("Deutsche Bank", "82070024", "BestSign-Push"),
                "Deutsche Bank Privat und Geschäftskunden");
        controller.init(target, "Bitte in der App bestätigen.");
    }

    private static String text(FxRobot robot, String query) {
        return robot.lookup(query).queryAs(Label.class).getText();
    }

    @Test
    void zeigtZugangVerfahrenUndTextDerBank(FxRobot robot) {
        assertThat(text(robot, "#bankLabel")).isEqualTo("Deutsche Bank");
        assertThat(text(robot, "#bankDetail"))
                .isEqualTo("Deutsche Bank Privat und Geschäftskunden · BLZ 82070024 · BestSign-Push");
        assertThat(text(robot, "#challengeLabel")).isEqualTo("Bitte in der App bestätigen.");
        assertThat(text(robot, "#confirmHint")).contains("„Deutsche Bank“").contains("„Freigegeben“");
        assertThat(robot.lookup("#stepLabel").queryAs(Node.class).isVisible()).isFalse();
        // Das Verfahren steht genau einmal im Dialog.
        String all = String.join("\n", robot.lookup(".label").queryAllAs(Label.class).stream().map(Label::getText).toList());
        assertThat(all.split("BestSign-Push", -1)).hasSize(2);
    }

    @Test
    void freigegebenBestaetigt(FxRobot robot) {
        robot.clickOn("#confirmButton");

        assertThat(controller.isConfirmed()).isTrue();
        assertThat(stage.isShowing()).isFalse();
    }

    @Test
    void abbrechenBestaetigtNicht(FxRobot robot) {
        robot.clickOn("#cancelButton");

        assertThat(controller.isConfirmed()).isFalse();
        assertThat(stage.isShowing()).isFalse();
    }
}
