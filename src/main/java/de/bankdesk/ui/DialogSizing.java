package de.bankdesk.ui;

import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import lombok.experimental.UtilityClass;

/**
 * Passt die Höhe nicht größenveränderbarer Dialoge an ihren Inhalt an. JavaFX berechnet die Fenstergröße
 * nur einmal und dabei umbrechende Labels einzeilig; außerdem wächst das Fenster nicht mit, wenn später
 * Hinweise oder Fehlermeldungen eingeblendet werden. Dann wird unten die Button-Zeile abgeschnitten.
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
        double difference = wanted - scene.getHeight();
        // Auf ganze Pixel gerundet; Bruchteile ignorieren, sonst wechselt die Höhe ständig.
        if (Math.abs(difference) >= 1) {
            stage.setHeight(stage.getHeight() + difference);
        }
    }
}
