package de.bankdesk.ui;

import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.stage.Screen;
import javafx.stage.Stage;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.util.WaitForAsyncUtils;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;

/** {@link MainWindowSizing} an einer echten Stage: Größe, Mindestgröße und Lage im nutzbaren Bereich. */
@ExtendWith(ApplicationExtension.class)
class MainWindowSizingStageTest {

    private static final double TOLERANCE = 0.5;

    private Stage open(FxRobot robot) {
        Stage[] stage = new Stage[1];
        robot.interact(() -> {
            stage[0] = new Stage();
            stage[0].setScene(new Scene(new BorderPane()));
            MainWindowSizing.apply(stage[0]);
            stage[0].show();
            MainWindowSizing.keepOnScreen(stage[0]);
        });
        WaitForAsyncUtils.waitForFxEvents();
        return stage[0];
    }

    @Test
    void hauptfensterBekommtBerechneteGroesseUndMindestgroesse(FxRobot robot) {
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Rectangle2D expected = MainWindowSizing.fit(screen);
        Stage stage = open(robot);

        assertThat(stage.getWidth()).isCloseTo(expected.getWidth(), offset(TOLERANCE));
        assertThat(stage.getHeight()).isCloseTo(expected.getHeight(), offset(TOLERANCE));
        double frameWidth = stage.getWidth() - stage.getScene().getWidth();
        double frameHeight = stage.getHeight() - stage.getScene().getHeight();
        assertThat(stage.getMinWidth())
                .isEqualTo(Math.min(MainWindowSizing.MIN_WIDTH + frameWidth, screen.getWidth()));
        assertThat(stage.getMinHeight())
                .isEqualTo(Math.min(MainWindowSizing.MIN_HEIGHT + frameHeight, screen.getHeight()));
        assertInside(stage, screen);

        robot.interact(stage::close);
    }

    @Test
    void fensterUeberDemRandWirdZurueckgeholt(FxRobot robot) {
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Stage stage = open(robot);

        // wie unter GTK: Fenster nachträglich höher und tiefer, als vorgegeben
        robot.interact(() -> {
            stage.setY(screen.getMaxY() - stage.getHeight() / 2);
            stage.setHeight(screen.getHeight() + 100);
            MainWindowSizing.fitIntoScreen(stage);
        });
        WaitForAsyncUtils.waitForFxEvents();

        assertInside(stage, screen);
        robot.interact(stage::close);
    }

    private static void assertInside(Stage stage, Rectangle2D screen) {
        assertThat(stage.getX()).isGreaterThanOrEqualTo(screen.getMinX() - TOLERANCE);
        assertThat(stage.getY()).isGreaterThanOrEqualTo(screen.getMinY() - TOLERANCE);
        assertThat(stage.getX() + stage.getWidth()).isLessThanOrEqualTo(screen.getMaxX() + TOLERANCE);
        assertThat(stage.getY() + stage.getHeight()).isLessThanOrEqualTo(screen.getMaxY() + TOLERANCE);
    }
}
