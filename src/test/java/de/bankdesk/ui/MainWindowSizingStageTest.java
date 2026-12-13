package de.bankdesk.ui;

import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.scene.layout.BorderPane;
import javafx.stage.Screen;
import javafx.stage.Stage;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.testfx.api.FxRobot;
import org.testfx.framework.junit5.ApplicationExtension;
import org.testfx.util.WaitForAsyncUtils;

import java.time.Duration;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.offset;

/** {@link MainWindowSizing} an einer echten Stage: Größe, Mindestgröße und Lage im nutzbaren Bereich. */
@ExtendWith(ApplicationExtension.class)
class MainWindowSizingStageTest {

    private static final double TOLERANCE = 0.5;

    private final FxRobot robot = new FxRobot();
    private Stage stage;

    @AfterEach
    void closeStage() {
        if (stage != null) {
            robot.interact(stage::close);
        }
    }

    private Stage open(Duration settleTime) {
        robot.interact(() -> {
            stage = new Stage();
            stage.setScene(new Scene(new BorderPane()));
            MainWindowSizing.apply(stage);
            stage.show();
            MainWindowSizing.keepOnScreen(stage, settleTime);
        });
        WaitForAsyncUtils.waitForFxEvents();
        return stage;
    }

    @Test
    void hauptfensterBekommtBerechneteGroesseUndMindestgroesse() {
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Rectangle2D expected = MainWindowSizing.fit(screen);
        open(MainWindowSizing.SETTLE_TIME);

        assertThat(stage.getWidth()).isCloseTo(expected.getWidth(), offset(TOLERANCE));
        assertThat(stage.getHeight()).isCloseTo(expected.getHeight(), offset(TOLERANCE));
        // Mindestgröße gilt für das ganze Fenster und wächst nicht mit dem Rahmen
        assertThat(stage.getMinWidth()).isEqualTo(Math.min(MainWindowSizing.MIN_WIDTH, screen.getWidth()));
        assertThat(stage.getMinHeight()).isEqualTo(Math.min(MainWindowSizing.MIN_HEIGHT, screen.getHeight()));
        assertInside(screen);
    }

    @Test
    void spaeteAenderungDesFenstermanagersWirdNachkorrigiert() {
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        open(Duration.ofMinutes(1));

        // wie unter GTK: Rahmen kommt verzögert dazu, das Fenster rutscht über den Rand. Höher als der
        // Bildschirm geht hier nicht: Ein solches Fenster kann die Headless-Plattform nicht zeichnen.
        robot.interact(() -> stage.setY(screen.getMaxY() - stage.getHeight() / 2));
        WaitForAsyncUtils.waitForFxEvents();

        assertInside(screen);
    }

    @Test
    void hoechstensZweiKorrekturenNachDemOeffnen() {
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        open(Duration.ofMinutes(1));
        for (int i = 0; i < MainWindowSizing.MAX_CORRECTIONS; i++) {
            robot.interact(() -> stage.setY(screen.getMaxY() - stage.getHeight() / 2));
            WaitForAsyncUtils.waitForFxEvents();
            assertInside(screen);
        }

        // Fenstermanager setzt erneut eine andere Lage: kein Hin und Her, das Fenster bleibt dort
        double movedY = screen.getMaxY() - stage.getHeight() / 2;
        robot.interact(() -> stage.setY(movedY));
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(stage.getY()).isEqualTo(movedY);
    }

    @Test
    void mindestgroesseWirdAufDenBildschirmBegrenzt() {
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        open(Duration.ofMillis(50));

        // in einem Durchlauf, damit das vergrößerte Fenster nie gezeichnet wird
        robot.interact(() -> {
            stage.setMinWidth(5000);
            stage.setMinHeight(5000);
            MainWindowSizing.fitIntoScreen(stage);
        });

        assertThat(stage.getMinWidth()).isEqualTo(MainWindowSizing.minimumFor(screen).getWidth());
        assertThat(stage.getMinHeight()).isEqualTo(MainWindowSizing.minimumFor(screen).getHeight());
        assertInside(screen);
    }

    @Test
    void nachDerEinschwingzeitBleibtVerschiebenDesBenutzersErhalten() throws InterruptedException {
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        open(Duration.ofMillis(50));
        Thread.sleep(100);

        double movedY = screen.getMaxY() - stage.getHeight() / 2;
        robot.interact(() -> stage.setY(movedY));
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(stage.getY()).isEqualTo(movedY);
    }

    @Test
    void maximiertesFensterBleibtUnberuehrt() {
        // Ein über den Rand ragendes maximiertes Fenster (Windows: etwa -8 px) kann die Headless-Plattform
        // nicht zeichnen; geprüft wird deshalb nur, dass der Zustand erhalten bleibt.
        open(Duration.ofMinutes(1));
        robot.interact(() -> stage.setMaximized(true));
        WaitForAsyncUtils.waitForFxEvents();
        Rectangle2D maximized = new Rectangle2D(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());

        robot.interact(() -> MainWindowSizing.fitIntoScreen(stage));
        WaitForAsyncUtils.waitForFxEvents();

        assertThat(stage.isMaximized()).isTrue();
        assertThat(new Rectangle2D(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight()))
                .isEqualTo(maximized);
    }

    private void assertInside(Rectangle2D screen) {
        assertThat(stage.getX()).isGreaterThanOrEqualTo(screen.getMinX() - TOLERANCE);
        assertThat(stage.getY()).isGreaterThanOrEqualTo(screen.getMinY() - TOLERANCE);
        assertThat(stage.getX() + stage.getWidth()).isLessThanOrEqualTo(screen.getMaxX() + TOLERANCE);
        assertThat(stage.getY() + stage.getHeight()).isLessThanOrEqualTo(screen.getMaxY() + TOLERANCE);
    }
}
