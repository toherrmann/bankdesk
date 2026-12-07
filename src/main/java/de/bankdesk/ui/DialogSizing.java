package de.bankdesk.ui;

import javafx.geometry.Rectangle2D;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Screen;
import javafx.stage.Stage;
import lombok.experimental.UtilityClass;

/**
 * Passt die Höhe nicht größenveränderbarer Dialoge an ihren Inhalt an. JavaFX berechnet die Fenstergröße
 * nur einmal und dabei umbrechende Labels einzeilig; außerdem wächst das Fenster nicht mit, wenn später
 * Hinweise oder Fehlermeldungen eingeblendet werden. Dann wird unten die Button-Zeile abgeschnitten.
 * Höchstens so hoch wie der nutzbare Bereich des Bildschirms: Ist der Inhalt höher, schrumpfen Tabellen und
 * Listen im Inhalt, und die Button-Zeile ({@code bottom} des {@code BorderPane}) bleibt sichtbar.
 */
@UtilityClass
public class DialogSizing {

    /** Nach jedem Layout-Durchlauf: Fensterhöhe auf die bevorzugte Höhe des Inhalts bei aktueller Breite setzen. */
    public static void fitHeightToContent(Stage stage) {
        Scene scene = stage.getScene();
        scene.addPostLayoutPulseListener(() -> adjust(stage));
    }

    static void adjust(Stage stage) {
        Scene scene = stage.getScene();
        Parent root = scene.getRoot();
        if (!stage.isShowing() || scene.getWidth() <= 0) {
            return;
        }
        double wanted = Math.ceil(root.prefHeight(scene.getWidth()));
        Rectangle2D screen = screenOf(stage);
        // Fensterrahmen und Titelleiste gehören zur Stage, nicht zur Scene
        double decoration = Math.max(0, stage.getHeight() - scene.getHeight());
        wanted = Math.min(wanted, Math.floor(screen.getHeight() - decoration));
        double difference = wanted - scene.getHeight();
        // Auf ganze Pixel gerundet; Bruchteile ignorieren, sonst wechselt die Höhe ständig.
        if (Math.abs(difference) >= 1) {
            stage.setHeight(stage.getHeight() + difference);
        }
        // Ragt das Fenster unten über den Bildschirm, nach oben schieben
        if (stage.getY() + stage.getHeight() > screen.getMaxY()) {
            stage.setY(Math.max(screen.getMinY(), screen.getMaxY() - stage.getHeight()));
        }
    }

    /** Nutzbarer Bereich (ohne Taskleiste) des Bildschirms, auf dem das Fenster liegt. */
    private static Rectangle2D screenOf(Stage stage) {
        return Screen.getScreensForRectangle(stage.getX(), stage.getY(), Math.max(1, stage.getWidth()),
                        Math.max(1, stage.getHeight())).stream()
                .findFirst().orElse(Screen.getPrimary()).getVisualBounds();
    }
}
