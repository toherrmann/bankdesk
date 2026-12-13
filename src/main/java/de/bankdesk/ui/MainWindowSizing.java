package de.bankdesk.ui;

import javafx.application.Platform;
import javafx.geometry.Rectangle2D;
import javafx.scene.Scene;
import javafx.stage.Screen;
import javafx.stage.Stage;
import lombok.experimental.UtilityClass;

/**
 * Größe des Hauptfensters passend zum Bildschirm. JavaFX begrenzt ein Fenster nicht auf den Bildschirm:
 * Mit fester Vorgabe (1600 × 900) ragte es bei Full HD mit 125 % Skalierung (1536 × 864 logisch) oder auf
 * 1366 × 768 über den Rand, und Status- und Aktionsleiste verschwanden darunter. Deshalb höchstens die
 * Vorgabegröße, sonst 90 % des nutzbaren Bereichs (ohne Taskleiste), mindestens {@link #MIN_WIDTH} ×
 * {@link #MIN_HEIGHT}, aber nie größer als der nutzbare Bereich; mittig darin.
 */
@UtilityClass
public class MainWindowSizing {

    static final double PREFERRED_WIDTH = 1600;
    static final double PREFERRED_HEIGHT = 900;
    /** Darunter bricht der Umsatzbereich (Kontenbaum + Tabelle mit {@code minWidth="600"}) unschön um. */
    static final double MIN_WIDTH = 1024;
    static final double MIN_HEIGHT = 640;
    private static final double SCREEN_SHARE = 0.9;

    /** Setzt Größe, Mindestgröße und Lage des Hauptfensters; vor {@code show()} aufrufen, danach {@link #keepOnScreen}. */
    public static void apply(Stage stage) {
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Rectangle2D window = fit(screen);
        stage.setMinWidth(Math.min(MIN_WIDTH, screen.getWidth()));
        stage.setMinHeight(Math.min(MIN_HEIGHT, screen.getHeight()));
        stage.setWidth(window.getWidth());
        stage.setHeight(window.getHeight());
        stage.setX(window.getMinX());
        stage.setY(window.getMinY());
    }

    /**
     * Nach {@code show()} aufrufen. Erst dann kennt JavaFX Rahmen und Titelleiste; unter Linux/GTK legt der
     * Fenstermanager sie unter Umständen zusätzlich um die vorgegebene Größe, und das Fenster ragt unten über
     * den Bildschirm. Deshalb hier die Mindestgröße um den Rahmen erhöhen (sie gilt für den Inhalt) und das
     * Fenster in den nutzbaren Bereich verkleinern und schieben. Ein zweites Mal im nächsten Durchlauf des
     * FX-Threads, falls der Fenstermanager den Rahmen erst verzögert meldet.
     */
    public static void keepOnScreen(Stage stage) {
        fitIntoScreen(stage);
        Platform.runLater(() -> fitIntoScreen(stage));
    }

    static void fitIntoScreen(Stage stage) {
        Scene scene = stage.getScene();
        if (!stage.isShowing() || scene == null || scene.getWidth() <= 0) {
            return;
        }
        Rectangle2D screen = screenOf(stage);
        double frameWidth = Math.max(0, stage.getWidth() - scene.getWidth());
        double frameHeight = Math.max(0, stage.getHeight() - scene.getHeight());
        // Mindestgröße zuerst: Sie kann das Fenster vergrößern, danach wird es in den Bildschirm geschoben
        stage.setMinWidth(Math.min(MIN_WIDTH + frameWidth, screen.getWidth()));
        stage.setMinHeight(Math.min(MIN_HEIGHT + frameHeight, screen.getHeight()));
        Rectangle2D window = new Rectangle2D(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());
        Rectangle2D inside = inside(window, screen);
        if (!inside.equals(window)) {
            stage.setWidth(inside.getWidth());
            stage.setHeight(inside.getHeight());
            stage.setX(inside.getMinX());
            stage.setY(inside.getMinY());
        }
    }

    /** Fenster höchstens so groß wie der Bildschirmbereich und so verschoben, dass es ganz darin liegt. */
    static Rectangle2D inside(Rectangle2D window, Rectangle2D screen) {
        double width = Math.min(window.getWidth(), screen.getWidth());
        double height = Math.min(window.getHeight(), screen.getHeight());
        double x = Math.clamp(window.getMinX(), screen.getMinX(), screen.getMaxX() - width);
        double y = Math.clamp(window.getMinY(), screen.getMinY(), screen.getMaxY() - height);
        return new Rectangle2D(x, y, width, height);
    }

    /** Nutzbarer Bereich (ohne Taskleiste) des Bildschirms, auf dem das Fenster liegt. */
    private static Rectangle2D screenOf(Stage stage) {
        return Screen.getScreensForRectangle(stage.getX(), stage.getY(), Math.max(1, stage.getWidth()),
                        Math.max(1, stage.getHeight())).stream()
                .findFirst().orElse(Screen.getPrimary()).getVisualBounds();
    }

    /** Fenstergröße (inklusive Rahmen und Titelleiste) und Lage für den nutzbaren Bildschirmbereich. */
    static Rectangle2D fit(Rectangle2D screen) {
        double width = size(screen.getWidth(), PREFERRED_WIDTH, MIN_WIDTH);
        double height = size(screen.getHeight(), PREFERRED_HEIGHT, MIN_HEIGHT);
        double x = screen.getMinX() + Math.floor((screen.getWidth() - width) / 2);
        double y = screen.getMinY() + Math.floor((screen.getHeight() - height) / 2);
        return new Rectangle2D(x, y, width, height);
    }

    private static double size(double available, double preferred, double minimum) {
        double wanted = Math.min(preferred, Math.floor(available * SCREEN_SHARE));
        return Math.min(available, Math.max(minimum, wanted));
    }
}
