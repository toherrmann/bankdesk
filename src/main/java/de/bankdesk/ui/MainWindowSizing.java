package de.bankdesk.ui;

import javafx.application.Platform;
import javafx.beans.InvalidationListener;
import javafx.beans.Observable;
import javafx.geometry.Dimension2D;
import javafx.geometry.Rectangle2D;
import javafx.stage.Screen;
import javafx.stage.Stage;
import lombok.experimental.UtilityClass;

import java.time.Duration;
import java.util.List;
import java.util.Optional;
import java.util.function.Supplier;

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
    /** Höchstens so viele Korrekturen nach dem Öffnen: sofort und einmal für einen verzögerten Rahmen. */
    static final int MAX_CORRECTIONS = 2;

    /** Setzt Größe, Mindestgröße und Lage des Hauptfensters; vor {@code show()} aufrufen, danach {@link #keepOnScreen}. */
    public static void apply(Stage stage) {
        apply(stage, Optional.empty());
    }

    /**
     * Wie {@link #apply(Stage)}, aber mit der zuletzt genutzten Lage und Größe, wenn sie noch auf einen Bildschirm
     * passt (Feature 43, {@link #restored}); maximiert wird erst nach {@code show()} ({@link #remember}).
     */
    public static void apply(Stage stage, Optional<UiState.WindowBounds> saved) {
        Rectangle2D screen = Screen.getPrimary().getVisualBounds();
        Rectangle2D window = saved.flatMap(bounds -> restored(bounds,
                        Screen.getScreens().stream().map(Screen::getBounds).toList(),
                        Screen.getScreens().stream().map(Screen::getVisualBounds).toList()))
                .orElseGet(() -> fit(screen));
        Dimension2D minimum = minimumFor(screen);
        stage.setMinWidth(minimum.getWidth());
        stage.setMinHeight(minimum.getHeight());
        stage.setWidth(window.getWidth());
        stage.setHeight(window.getHeight());
        stage.setX(window.getMinX());
        stage.setY(window.getMinY());
    }

    /**
     * Nach {@code show()} aufrufen. Erst dann legt der Fenstermanager Rahmen und Titelleiste um das Fenster;
     * unter Linux/GTK kommen sie unter Umständen zur vorgegebenen Größe hinzu, und das auch verzögert, sodass
     * das Fenster unten über den Bildschirm ragt. Deshalb sofort und nach einer Größen- oder Lageänderung in den
     * ersten {@link #SETTLE_TIME} das Fenster in den nutzbaren Bereich holen, insgesamt aber höchstens
     * {@link #MAX_CORRECTIONS}-mal (sofort und einmal für einen verzögerten Rahmen), damit es kein Hin und Her
     * mit dem Fenstermanager gibt. Danach nicht mehr: Was der Benutzer selbst verschiebt, bleibt, wie es ist.
     */
    public static void keepOnScreen(Stage stage) {
        keepOnScreen(stage, SETTLE_TIME);
    }

    static void keepOnScreen(Stage stage, Duration settleTime) {
        int[] corrections = {fitIntoScreen(stage) ? 1 : 0};
        if (corrections[0] >= MAX_CORRECTIONS) {
            return;
        }
        long deadline = System.nanoTime() + settleTime.toNanos();
        boolean[] scheduled = {false};
        InvalidationListener listener = new InvalidationListener() {
            @Override
            public void invalidated(Observable observable) {
                if (System.nanoTime() > deadline) {
                    removeFrom(stage, this);
                    return;
                }
                // Mehrere Änderungen (x, y, Breite, Höhe) zu einer Korrektur zusammenfassen. Auch die eigene
                // Korrektur löst den Listener aus; deshalb wird das Zählen in der Korrektur geprüft, nicht hier.
                if (!scheduled[0]) {
                    scheduled[0] = true;
                    Platform.runLater(() -> {
                        scheduled[0] = false;
                        if (corrections[0] >= MAX_CORRECTIONS) {
                            return;
                        }
                        if (fitIntoScreen(stage)) {
                            corrections[0]++;
                        }
                        if (corrections[0] >= MAX_CORRECTIONS) {
                            removeFrom(stage, this);
                        }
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
     * (Windows: etwa -8 px), Setzen der Größe höbe den Zustand auf. Die Mindestgröße wird vorher auf den
     * Bildschirm begrenzt, auf dem das Fenster liegt; sonst könnte es auf einem kleinen Zweitbildschirm nicht
     * weit genug schrumpfen ({@link #apply} kennt nur den Hauptbildschirm). Abweichungen unter einem Pixel
     * (Bruchteile bei HiDPI-Skalierung) gelten nicht als Korrektur.
     *
     * @return ob das Fenster verändert wurde
     */
    static boolean fitIntoScreen(Stage stage) {
        if (!stage.isShowing() || stage.isMaximized() || stage.isFullScreen() || stage.isIconified()) {
            return false;
        }
        Rectangle2D screen = screenOf(boundsOf(stage));
        Dimension2D minimum = minimumFor(screen);
        stage.setMinWidth(minimum.getWidth());
        stage.setMinHeight(minimum.getHeight());
        // Erst danach lesen: Eine höhere Mindestgröße vergrößert das Fenster sofort.
        Rectangle2D window = boundsOf(stage);
        Rectangle2D inside = inside(window, screen);
        if (nearlyEqual(inside, window)) {
            return false;
        }
        stage.setWidth(inside.getWidth());
        stage.setHeight(inside.getHeight());
        stage.setX(inside.getMinX());
        stage.setY(inside.getMinY());
        return true;
    }

    private static Rectangle2D boundsOf(Stage stage) {
        return new Rectangle2D(stage.getX(), stage.getY(), stage.getWidth(), stage.getHeight());
    }

    /** Gleich bis auf weniger als einen Pixel in Lage und Größe. */
    static boolean nearlyEqual(Rectangle2D a, Rectangle2D b) {
        return Math.abs(a.getMinX() - b.getMinX()) < 1 && Math.abs(a.getMinY() - b.getMinY()) < 1
                && Math.abs(a.getWidth() - b.getWidth()) < 1 && Math.abs(a.getHeight() - b.getHeight()) < 1;
    }

    /** Mindestgröße des Fensters: {@link #MIN_WIDTH} × {@link #MIN_HEIGHT}, höchstens der Bildschirmbereich. */
    static Dimension2D minimumFor(Rectangle2D screen) {
        return new Dimension2D(Math.min(MIN_WIDTH, screen.getWidth()), Math.min(MIN_HEIGHT, screen.getHeight()));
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

    /**
     * Gespeicherte Lage und Größe auf dem Bildschirm, mit dem sie sich am meisten überschneiden, in dessen nutzbaren
     * Bereich geholt (kleinere Auflösung: kleiner, Rand: verschoben). Liegen sie auf keinem Bildschirm mehr (z. B.
     * zweiter Monitor abgesteckt), leer: dann gilt die Vorgabe.
     */
    static Optional<Rectangle2D> restored(UiState.WindowBounds saved, List<Rectangle2D> screens,
                                          List<Rectangle2D> visualBounds) {
        Rectangle2D window = new Rectangle2D(saved.x(), saved.y(), saved.width(), saved.height());
        int index = largestOverlap(window, screens);
        if (index < 0) {
            return Optional.empty();
        }
        Rectangle2D screen = visualBounds.get(index);
        Dimension2D minimum = minimumFor(screen);
        Rectangle2D sized = new Rectangle2D(window.getMinX(), window.getMinY(),
                Math.max(window.getWidth(), minimum.getWidth()), Math.max(window.getHeight(), minimum.getHeight()));
        return Optional.of(inside(sized, screen));
    }

    /**
     * Nach {@code show()}: maximiert, wenn es beim letzten Beenden maximiert war, und merkt sich Lage und Größe, solange
     * das Fenster weder maximiert noch minimiert ist, damit „Wiederherstellen“ beim nächsten Mal die alte Größe bringt.
     * Geprüft wird erst im nächsten Durchlauf, weil der Fenstermanager beim Maximieren zuerst die Größe und dann den
     * Zustand melden kann.
     *
     * @return liefert beim Aufruf die zu speichernden Maße (beim Schließen aufrufen)
     */
    public static Supplier<UiState.WindowBounds> remember(Stage stage, Optional<UiState.WindowBounds> saved) {
        Rectangle2D[] normal = {boundsOf(stage)};
        InvalidationListener listener = o -> Platform.runLater(() -> {
            if (stage.isShowing() && !stage.isMaximized() && !stage.isIconified() && !stage.isFullScreen()) {
                normal[0] = boundsOf(stage);
            }
        });
        stage.xProperty().addListener(listener);
        stage.yProperty().addListener(listener);
        stage.widthProperty().addListener(listener);
        stage.heightProperty().addListener(listener);
        if (saved.map(UiState.WindowBounds::maximized).orElse(false)) {
            stage.setMaximized(true);
        }
        return () -> new UiState.WindowBounds(normal[0].getMinX(), normal[0].getMinY(), normal[0].getWidth(),
                normal[0].getHeight(), stage.isMaximized());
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
