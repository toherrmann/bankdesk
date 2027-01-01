package de.bankdesk.ui;

import javafx.scene.control.Button;
import javafx.stage.Stage;
import javafx.stage.WindowEvent;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.framework.junit5.Start;
import org.testfx.framework.junit5.Stop;

import java.util.concurrent.atomic.AtomicBoolean;

import static org.assertj.core.api.Assertions.assertThat;

@ExtendWith(ApplicationExtension.class)
class RestartWindowControllerTest {

    private final AtomicBoolean exited = new AtomicBoolean();
    private RestartWindowController controller;
    private Stage stage;

    @Start
    void start(Stage shared) {
        // Eigenes Fenster: Das gemeinsame von TestFX behielte feste Größe und gesperrtes Schließen für die nächsten Tests
        stage = new Stage();
        controller = RestartWindowController.open(stage, () -> exited.set(true));
    }

    @Stop
    void stop() {
        stage.hide();
    }

    @Test
    void zeigtFortschrittUndLaesstSichNichtSchliessen(FxRobot robot) {
        assertThat(robot.lookup("#progress").query().isVisible()).isTrue();
        assertThat(robot.lookup("#quitButton").query().isVisible()).isFalse();

        robot.interact(() -> stage.fireEvent(new WindowEvent(stage, WindowEvent.WINDOW_CLOSE_REQUEST)));

        assertThat(stage.isShowing()).isTrue();
        assertThat(exited).isFalse();
    }

    @Test
    void nachFehlerMeldungUndBeenden(FxRobot robot) {
        robot.interact(controller::showFailed);

        assertThat(robot.lookup("#progress").query().isVisible()).isFalse();
        assertThat(robot.lookup("#messageLabel").queryLabeled().getText()).contains("nicht geklappt", "von Hand starten");
        Button quit = robot.lookup("#quitButton").queryButton();
        robot.interact(quit::fire);
        assertThat(exited).isTrue();
    }
}
