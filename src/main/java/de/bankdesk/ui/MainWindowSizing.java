package de.bankdesk.ui;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.geometry.Rectangle2D;
import javafx.stage.Screen;
import javafx.stage.Stage;
import lombok.experimental.UtilityClass;

import java.time.Duration;
import java.util.List;

/**
 * Größe des Hauptfensters passend zum Bildschirm. JavaFX begrenzt ein Fenster nicht auf den Bildschirm:
 * Mit fester Vorgabe (1600 × 900) ragte es bei Full HD mit 125 % Skalierung (1536 × 864 logisch) oder auf
 * 1366 × 768 über den Rand, und Status- und Aktionsleiste verschwanden darunter. Deshalb höchstens die
 * Vorgabegröße, sonst 90 % des nutzbaren Bereichs (ohne Taskleiste), mindestens {@link #MIN_WIDTH} ×
 * {@link #MIN_HEIGHT}, aber nie größer als der nutzbare Bereich; mittig darin. Alle Größen, auch die
 * Mindestgröße, gelten wie bei JavaFX üblich für das ganze Fenster mit Rahmen und Titelleiste.
 */
@UtilityClass
public class MainWindowSizing {

    static final double PREFERRED_WIDTH = 1600;
    static final double PREFERRED_HEIGHT = 900;
    /** Darunter bricht der Umsatzbereich (Kontenbaum + Tabelle mit {@code minWidth="600"}) unschön um. */
    static final double MIN_WIDTH = 1024;
    static final double MIN_HEIGHT = 640;
    private static final double SCREEN_SHARE = 0.9;
    /** So lange nach dem Öffnen wird das Fenster nachkorrigiert, wenn der Fenstermanager es noch ändert. */
    static final Duration SETTLE_TIME = Duration.ofSeconds(2);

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
     * Nach {@code show()} aufrufen. Erst dann legt der Fenstermanager Rahmen und Titelleiste um das Fenster;
     * unter Linux/GTK kommen sie unter Umständen zur vorgegebenen Größe hinzu, und das auch verzögert, sodass
     * das Fenster unten über den Bildschirm ragt. Deshalb sofort und bei jeder Größen- oder Lageänderung in den
     * ersten {@link #SETTLE_TIME} das Fenster in den nutzbaren Bereich holen. Danach nicht mehr: Was der
     * Benutzer selbst verschiebt, bleibt, wie es ist.
     */
    public static void keepOnScreen(Stage stage) {
        keepOnScreen(stage, SETTLE_TIME);
    }

    static void keepOnScreen(Stage stage, Duration settleTime) {
        fitIntoScreen(stage);
        long deadline = System.nanoTime() + settleTime.toNanos();
        boolean[] scheduled = {false};
        InvalidationListener listener = new InvalidationListener() {
            @Override
            public void invalidated(Observable observable) {
                if (System.nanoTime() > deadline) {
                    removeFrom(stage, this);
                    return;
                }
                // Mehrere Änderungen (x, y, Breite, Höhe) zu einer Korrektur zusammenfassen
                if (!scheduled[0]) {
                    scheduled[0] = true;
                    Platform.runLater(() -> {
                        scheduled[0] = false;
                        fitIntoScreen(stage);
                    });
                }
            }
        };
        stage.xProperty().addListener(listener);
        stage.yProperty().addListener(listener);
        stage.widthProperty().addListener(listener);
        stage.heightProperty().addListener(listener);
    }

    private static void removeFrom(Stage stage, InvalidationListener listener) {
        stage.xProperty().removeListener(listener);
        stage.yProperty().removeListener(listener);
        stage.widthProperty().removeListener(listener);
        stage.heightProperty().removeListener(listener);
    }

    /**
     * Verkleinert und verschiebt das Fenster in den nutzbaren Bereich seines Bildschirms. Ein maximiertes,
     * minimiertes oder Vollbild-Fenster bleibt unberührt: Seine Grenzen liegen bewusst am oder über dem Rand
     * (Windows: etwa -8 px), Setzen der Größe höbe den Zustand auf.
     */
    static void fitIntoScreen(Stage stage) {
        if (!stage.isShowing() || stage.isMaximized() || stage.isFullScreen() || stage.isIconified()) {
            return;
        }
        Rectangle2D window = new Rectangle2D(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());
        Rectangle2D inside = inside(window, screenOf(window));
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

    /** Nutzbarer Bereich (ohne Taskleiste) des Bildschirms, auf dem der größte Teil des Fensters liegt. */
    private static Rectangle2D screenOf(Rectangle2D window) {
        List<Screen> screens = Screen.getScreens();
        int index = largestOverlap(window, screens.stream().map(Screen::getBounds).toList());
        return (index < 0 ? Screen.getPrimary() : screens.get(index)).getVisualBounds();
    }

    /** Index des Bildschirms mit der größten Schnittfläche mit dem Fenster, -1 ohne Überschneidung. */
    static int largestOverlap(Rectangle2D window, List<Rectangle2D> screens) {
        int best = -1;
        double bestArea = 0;
        for (int i = 0; i < screens.size(); i++) {
            Rectangle2D screen = screens.get(i);
            double width = Math.min(window.getMaxX(), screen.getMaxX()) - Math.max(window.getMinX(), screen.getMinX());
            double height = Math.min(window.getMaxY(), screen.getMaxY()) - Math.max(window.getMinY(), screen.getMinY());
            double area = Math.max(0, width) * Math.max(0, height);
            if (area > bestArea) {
                best = i;
                bestArea = area;
            }
        }
        return best;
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
