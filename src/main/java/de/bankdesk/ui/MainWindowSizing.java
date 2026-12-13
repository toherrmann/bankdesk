package de.bankdesk.ui;

import javafx.geometry.Rectangle2D;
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

    /** Setzt Größe, Mindestgröße und Lage des Hauptfensters; vor {@code show()} aufrufen. */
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
