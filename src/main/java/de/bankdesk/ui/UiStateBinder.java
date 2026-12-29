package de.bankdesk.ui;

import javafx.application.Platform;
import javafx.event.EventHandler;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.scene.control.ScrollPane;
import javafx.scene.control.SplitPane;
import javafx.scene.control.Tab;
import javafx.scene.control.TabPane;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TitledPane;
import javafx.scene.input.MouseEvent;

import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Supplier;

/**
 * Verbindet Tabellen und geteilte Bereiche einer geladenen FXML mit {@link UiState} (Feature 43): setzt gespeicherte
 * Spaltenbreiten und Trennerpositionen und übernimmt beim Schließen, was der Benutzer selbst gezogen hat. Erkannt
 * wird das am Ziehen im Spaltenkopf bzw. am Trenner (Maus gedrückt dort, danach andere Maße). Breiten, die eine Tabelle
 * selbst anpasst (Fensterbreite, Spaltenregel, Controller), bleiben so automatisch und werden nicht festgeschrieben.
 *
 * <p>Schlüssel ist die {@code id} (aus der {@code fx:id}); Tabellen, Spalten und SplitPanes ohne sie bleiben außen
 * vor. Die IDs von Tabellen und SplitPanes sind über alle FXML-Dateien eindeutig ({@code FxmlIdsTest}).
 */
public final class UiStateBinder {

    /** Markiert eine SplitPane mit gespeicherter Position; dann setzt der Controller seine Vorgabe nicht. */
    private static final String SAVED_DIVIDER = UiStateBinder.class.getName() + ".savedDivider";

    private UiStateBinder() {
    }

    /**
     * Setzt gespeicherte Werte für alle Tabellen und SplitPanes unter {@code root} (auch in SplitPanes, ScrollPanes
     * und Tabs, deren Inhalt vor dem ersten Anzeigen noch kein Kind ist). Im FX-Thread vor dem Anzeigen aufrufen.
     *
     * @return übernimmt beim Aufruf die vom Benutzer gezogenen Maße in {@code state} (beim Schließen aufrufen)
     */
    public static Runnable bind(Parent root, UiState state) {
        List<Runnable> captures = new ArrayList<>();
        for (Node node : nodes(root)) {
            if (node instanceof TableView<?> table && table.getId() != null) {
                captures.add(bindTable(table, state));
            } else if (node instanceof SplitPane pane && pane.getId() != null) {
                captures.add(bindSplitPane(pane, state));
            }
        }
        return () -> captures.forEach(Runnable::run);
    }

    /** Ob für diese SplitPane eine gespeicherte Position gilt (sie wird beim ersten Anzeigen gesetzt). */
    public static boolean hasSavedDivider(SplitPane pane) {
        return pane.getProperties().containsKey(SAVED_DIVIDER);
    }

    private static Runnable bindTable(TableView<?> table, UiState state) {
        Map<String, Double> saved = state.columnWidths(table.getId());
        for (TableColumn<?, ?> column : leafColumns(table)) {
            Double width = remembered(column) ? saved.get(column.getId()) : null;
            if (width != null) {
                column.setPrefWidth(width);
            }
        }
        boolean[] adjusted = {false};
        whenDragged(table, "column-header-background", () -> widths(table), () -> adjusted[0] = true);
        return () -> {
            if (adjusted[0]) {
                state.setColumnWidths(table.getId(), widths(table));
            }
        };
    }

    private static Runnable bindSplitPane(SplitPane pane, UiState state) {
        List<Double> saved = state.dividers(pane.getId());
        if (!saved.isEmpty() && saved.size() == pane.getDividers().size()) {
            pane.getProperties().put(SAVED_DIVIDER, Boolean.TRUE);
            placeWhenShown(pane, saved);
        }
        boolean[] dragged = {false};
        whenDragged(pane, "split-pane-divider", () -> positions(pane), () -> dragged[0] = true);
        return () -> {
            if (dragged[0]) {
                state.setDividers(pane.getId(), positions(pane));
            }
        };
    }

    /**
     * Setzt die Trenner nach dem ersten Layout-Durchlauf mit angezeigtem Fenster, in dem die SplitPane sichtbar ist:
     * Vorher verschiebt die SplitPane sie beim Layout in falscher Größe (wie in {@code BookingsController.placeDivider}).
     */
    private static void placeWhenShown(SplitPane pane, List<Double> positions) {
        Runnable[] place = new Runnable[1];
        place[0] = () -> {
            // erst mit angezeigtem Fenster: Beim Layout davor ist die SplitPane noch klein, und beim Vergrößern behält
            // sie die Breite des ersten Bereichs in Pixeln
            if (pane.getScene().getWindow() == null || !pane.getScene().getWindow().isShowing()
                    || pane.getWidth() <= 0 || pane.getHeight() <= 0 || !shown(pane)) {
                return;
            }
            pane.getScene().removePostLayoutPulseListener(place[0]);
            pane.setDividerPositions(positions.stream().mapToDouble(Double::doubleValue).toArray());
        };
        pane.sceneProperty().addListener((o, old, scene) -> {
            if (old != null) {
                old.removePostLayoutPulseListener(place[0]);
            }
            if (scene != null && hasSavedDivider(pane)) {
                scene.addPostLayoutPulseListener(place[0]);
            }
        });
        Scene scene = pane.getScene();
        if (scene != null) {
            scene.addPostLayoutPulseListener(place[0]);
        }
    }

    /** Sichtbar und eingeblendet bis zur Wurzel (Bereiche des Hauptfensters sind sonst unsichtbar und ohne Layout). */
    private static boolean shown(Node node) {
        for (Node current = node; current != null; current = current.getParent()) {
            if (!current.isVisible() || !current.isManaged() && current != node) {
                return false;
            }
        }
        return true;
    }

    /**
     * Meldet {@code changed}, wenn nach einem Mausdruck in einem Knoten mit der Style-Klasse {@code area} (Spaltenkopf,
     * Trenner) die Maße andere sind. Verglichen wird nach dem Loslassen und nach dem Klick (Doppelklick auf die
     * Spaltengrenze passt die Breite erst dann an), jeweils nach den Handlern der Steuerelemente.
     */
    private static <T> void whenDragged(Node target, String area, Supplier<T> measure,
                                        Runnable changed) {
        List<T> before = new ArrayList<>(1);
        target.addEventFilter(MouseEvent.MOUSE_PRESSED, event -> {
            before.clear();
            if (event.getPickResult() != null && within(event.getPickResult().getIntersectedNode(), area, target)) {
                before.add(measure.get());
            }
        });
        EventHandler<MouseEvent> compare = event -> {
            if (before.isEmpty()) {
                return;
            }
            T snapshot = before.get(0);
            Platform.runLater(() -> {
                if (!snapshot.equals(measure.get())) {
                    changed.run();
                }
            });
        };
        target.addEventFilter(MouseEvent.MOUSE_RELEASED, compare);
        target.addEventFilter(MouseEvent.MOUSE_CLICKED, compare);
    }

    private static boolean within(Node node, String styleClass, Node stop) {
        for (Node current = node; current != null && current != stop; current = current.getParent()) {
            if (current.getStyleClass().contains(styleClass)) {
                return true;
            }
        }
        return false;
    }

    /** Breiten der Spalten mit ID in ganzen Pixeln, in Spaltenreihenfolge. */
    static Map<String, Double> widths(TableView<?> table) {
        Map<String, Double> widths = new LinkedHashMap<>();
        for (TableColumn<?, ?> column : leafColumns(table)) {
            if (remembered(column)) {
                widths.put(column.getId(), (double) Math.round(column.getWidth()));
            }
        }
        return widths;
    }

    /** Trennerpositionen auf vier Stellen gerundet. */
    static List<Double> positions(SplitPane pane) {
        return pane.getDividers().stream().map(d -> Math.round(d.getPosition() * 10_000) / 10_000.0).toList();
    }

    /**
     * Spalten mit ID, deren Breite nicht gebunden ist: Eine gebundene Breite (z. B. die Füllspalte der Kontenliste,
     * {@code BookingsController}) rechnet der Controller selbst, und {@code setPrefWidth} würfe dort eine Exception.
     */
    private static boolean remembered(TableColumn<?, ?> column) {
        return column.getId() != null && !column.prefWidthProperty().isBound();
    }

    private static List<TableColumn<?, ?>> leafColumns(TableView<?> table) {
        List<TableColumn<?, ?>> leaves = new ArrayList<>();
        addLeaves(table.getColumns(), leaves);
        return leaves;
    }

    private static void addLeaves(List<? extends TableColumn<?, ?>> columns, List<TableColumn<?, ?>> leaves) {
        for (TableColumn<?, ?> column : columns) {
            if (column.getColumns().isEmpty()) {
                leaves.add(column);
            } else {
                addLeaves(column.getColumns(), leaves);
            }
        }
    }

    /**
     * Alle Knoten unter {@code root}. Inhalte von SplitPane, ScrollPane, TitledPane und TabPane sind vor dem ersten
     * Anzeigen (ohne Skin) keine Kinder; deshalb über deren eigene Listen.
     */
    static List<Node> nodes(Parent root) {
        Set<Node> seen = Collections.newSetFromMap(new IdentityHashMap<>());
        List<Node> result = new ArrayList<>();
        collect(root, seen, result);
        return result;
    }

    private static void collect(Node node, Set<Node> seen, List<Node> result) {
        if (node == null || !seen.add(node)) {
            return;
        }
        result.add(node);
        switch (node) {
            case SplitPane pane -> pane.getItems().forEach(item -> collect(item, seen, result));
            case ScrollPane pane -> collect(pane.getContent(), seen, result);
            case TitledPane pane -> collect(pane.getContent(), seen, result);
            case TabPane pane -> {
                for (Tab tab : pane.getTabs()) {
                    collect(tab.getContent(), seen, result);
                }
            }
            default -> { }
        }
        if (node instanceof Parent parent) {
            parent.getChildrenUnmodifiable().forEach(child -> collect(child, seen, result));
        }
    }
}
