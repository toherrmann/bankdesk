package de.bankdesk.ui;

import javafx.scene.Node;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.scene.layout.HBox;
import lombok.experimental.UtilityClass;

/**
 * Passt die Kopfzeile des Hauptfensters an seine Breite an, damit das Logo rechts nie abgeschnitten wird: Die
 * Navigation braucht mit Icon und Text nebeneinander mehr Platz, als ein kleines Fenster hat. Drei Stufen als
 * Style-Klasse an der Kopfzeile (Aussehen in {@code bankdesk.css}): {@link Mode#WIDE} Icon neben Text,
 * {@link Mode#COMPACT} Icon über Text, {@link Mode#ICONS} nur Icons (Text im Tooltip, ohne Untertitel des Logos).
 * Die Breiten werden je Stufe gemessen, nicht fest eingetragen; die Stufe hängt nur von der Breite der Kopfzeile ab,
 * die das Fenster vorgibt, deshalb springt sie nicht hin und her.
 */
@UtilityClass
public class HeaderLayout {

    /** Stufen von breit nach schmal; {@code styleClass} hängt an der Kopfzeile. */
    public enum Mode {
        WIDE("wide"), COMPACT("compact"), ICONS("icons");

        final String styleClass;

        Mode(String styleClass) {
            this.styleClass = styleClass;
        }
    }

    static final String SUBTITLE = "app-subtitle";

    /** Tooltips setzen und die Stufe bei jeder Breitenänderung neu wählen. */
    public static void install(HBox header) {
        header.getChildren().stream().filter(ToggleButton.class::isInstance).map(ToggleButton.class::cast)
                .filter(button -> button.getTooltip() == null)
                .forEach(button -> button.setTooltip(new Tooltip(button.getText())));
        header.widthProperty().addListener((o, a, b) -> update(header));
        update(header);
    }

    /** Erste Stufe, deren bevorzugte Breite in {@code available} passt, sonst {@link Mode#ICONS}. */
    static Mode modeFor(double available, double wideWidth, double compactWidth) {
        if (wideWidth <= available) {
            return Mode.WIDE;
        }
        return compactWidth <= available ? Mode.COMPACT : Mode.ICONS;
    }

    /** Misst die Stufen und setzt die passende. Ohne Breite (noch nicht im Fenster) bleibt alles, wie es ist. */
    static void update(HBox header) {
        if (header.getWidth() <= 0 || header.getScene() == null) {
            return;
        }
        double wide = measure(header, Mode.WIDE);
        double compact = measure(header, Mode.COMPACT);
        apply(header, modeFor(header.getWidth(), wide, compact));
    }

    /** Aktuelle Stufe der Kopfzeile. */
    static Mode modeOf(HBox header) {
        for (Mode mode : Mode.values()) {
            if (header.getStyleClass().contains(mode.styleClass)) {
                return mode;
            }
        }
        return Mode.WIDE;
    }

    private static double measure(HBox header, Mode mode) {
        apply(header, mode);
        header.applyCss();
        return header.prefWidth(-1);
    }

    private static void apply(HBox header, Mode mode) {
        for (Mode other : Mode.values()) {
            header.getStyleClass().remove(other.styleClass);
        }
        header.getStyleClass().add(mode.styleClass);
        boolean subtitle = mode != Mode.ICONS;
        for (Node node : header.lookupAll("." + SUBTITLE)) {
            node.setVisible(subtitle);
            node.setManaged(subtitle);
        }
    }
}
