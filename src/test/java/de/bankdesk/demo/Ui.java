package de.bankdesk.demo;

import javafx.event.Event;
import javafx.geometry.Bounds;
import javafx.geometry.Point2D;
import javafx.scene.Node;
import javafx.scene.Parent;
import javafx.scene.control.ButtonBase;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Labeled;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableColumnBase;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextInputControl;
import javafx.scene.control.TreeTableView;
import javafx.scene.input.MouseButton;
import javafx.scene.input.MouseEvent;
import javafx.scene.input.PickResult;
import javafx.stage.PopupWindow;
import javafx.stage.Stage;
import javafx.stage.Window;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BooleanSupplier;
import java.util.function.Predicate;

/**
 * Bedient die Oberfläche für die Aufnahme wie ein Benutzer: Zeiger zum Ziel bewegen, Klick anzeigen, dann die
 * Aktion im JavaFX-Thread auslösen. Klicks werden nicht über einen Robot geschickt (die Headless-Plattform hat
 * nur einen Bildschirm von 1000 × 1000 Pixeln), sondern direkt ausgelöst: Buttons per {@code fire()}, Zeilen per
 * {@link MouseEvent}, Text Zeichen für Zeichen.
 */
final class Ui {

    /** Breiteste Spalte; längere Texte (Verwendungszweck) werden gekürzt, statt die Tabelle zu sprengen. */
    private static final double MAX_COLUMN = 560;

    private final Stage main;
    private final Recorder rec;
    /** Breite je Spalte, die schon einmal nötig war: Spalten wachsen nur, damit nichts hin und her springt. */
    private final Map<TableColumnBase<?, ?>, Double> fitted = new HashMap<>();

    Ui(Stage main, Recorder rec) {
        this.main = main;
        this.rec = rec;
        rec.beforeCapture(this::fitColumns);
    }

    // ---- Suchen -------------------------------------------------------------------------------

    /** Sichtbarer Knoten im Hauptfenster (die Bereiche teilen sich fx:ids, nur einer ist sichtbar). */
    Node find(String selector) {
        return Fx.call(() -> visible(main.getScene().getRoot(), selector)
                .orElseThrow(() -> new IllegalStateException("Nicht gefunden: " + selector)));
    }

    /** Knoten im obersten Dialog. */
    Node inDialog(String selector) {
        return Fx.call(() -> visible(topDialog().getScene().getRoot(), selector)
                .orElseThrow(() -> new IllegalStateException("Nicht im Dialog gefunden: " + selector)));
    }

    /** Button mit diesem Text im obersten Dialog bzw. ohne Dialog im Hauptfenster. */
    Node button(String text) {
        return Fx.call(() -> {
            Stage dialog = topDialogOrNull();
            Parent root = (dialog != null ? dialog : main).getScene().getRoot();
            return all(root, ".button").stream()
                    .filter(n -> n instanceof Labeled l && text.equals(l.getText()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Kein Button „" + text + "“"));
        });
    }

    /** Zeile einer Tabelle, deren Eintrag passt (muss sichtbar sein). */
    @SuppressWarnings("unchecked")
    <T> Node row(Node table, Predicate<T> match) {
        return Fx.call(() -> {
            ((Parent) table).layout();
            return table.lookupAll(".table-row-cell").stream()
                    .filter(n -> n instanceof TableRow<?> r && r.getItem() != null && r.isVisible()
                            && match.test((T) r.getItem()))
                    .findFirst()
                    .orElseThrow(() -> new IllegalStateException("Keine passende Zeile"));
        });
    }

    Stage topDialog() {
        Stage dialog = topDialogOrNull();
        if (dialog == null) {
            throw new IllegalStateException("Kein Dialog offen");
        }
        return dialog;
    }

    private Stage topDialogOrNull() {
        List<Window> windows = new ArrayList<>(Window.getWindows());
        for (int i = windows.size() - 1; i >= 0; i--) {
            if (windows.get(i) instanceof Stage stage && stage != main && stage.isShowing()) {
                return stage;
            }
        }
        return null;
    }

    String dialogTitle() {
        return Fx.call(() -> {
            Stage dialog = topDialogOrNull();
            return dialog == null ? null : dialog.getTitle();
        });
    }

    private static Optional<Node> visible(Parent root, String selector) {
        return all(root, selector).stream().findFirst();
    }

    private static List<Node> all(Parent root, String selector) {
        return root.lookupAll(selector).stream().filter(Ui::treeVisible).toList();
    }

    private static boolean treeVisible(Node node) {
        for (Node n = node; n != null; n = n.getParent()) {
            if (!n.isVisible()) {
                return false;
            }
        }
        return true;
    }

    // ---- Bedienen -----------------------------------------------------------------------------

    /** Zeiger hin, Klick zeigen, Button auslösen (ohne zu warten, er kann einen modalen Dialog öffnen). */
    void click(Node node) {
        rec.moveTo(node);
        rec.clickMark();
        if (node instanceof ButtonBase button) {
            Fx.later(button::fire);
        } else {
            Fx.later(() -> fireClick(node, 1));
        }
        Fx.sleep(120);
        Fx.settle();
    }

    void doubleClick(Node node) {
        rec.moveTo(node);
        rec.clickMark();
        rec.clickMark();
        Fx.later(() -> fireClick(node, 2));
        Fx.sleep(150);
        Fx.settle();
    }

    /** Doppelklick auf eine Tabellenzeile: Zeile markieren, dann Doppelklick auf eine ihrer Zellen. */
    void doubleClickRow(Node row) {
        Node cell = Fx.call(() -> ((Parent) row).getChildrenUnmodifiable().stream()
                .filter(n -> n instanceof TableCell<?, ?>).findFirst().orElse(row));
        rec.moveTo(cell);
        selectRow(row);
        rec.clickMark();
        rec.clickMark();
        Fx.later(() -> fireClick(cell, 2));
        Fx.sleep(150);
        Fx.settle();
    }

    /** Klick auf eine Tabellenzeile: markiert sie. */
    void clickRow(Node row) {
        rec.moveTo(row, 0.3, 0.5);
        rec.clickMark();
        selectRow(row);
    }

    @SuppressWarnings({"unchecked", "rawtypes"})
    private void selectRow(Node row) {
        Fx.run(() -> {
            TableRow r = (TableRow) row;
            TableView table = r.getTableView();
            table.requestFocus();
            table.getSelectionModel().clearAndSelect(r.getIndex());
        });
    }

    /** Tippt Text Zeichen für Zeichen in ein Feld (vorhandenen Text ersetzt es). */
    void type(Node node, String text) {
        TextInputControl field = (TextInputControl) node;
        rec.moveTo(node, 0.5, 0.5);
        rec.clickMark();
        Fx.run(() -> {
            field.requestFocus();
            field.clear();
        });
        int perFrame = text.length() > 24 ? 3 : 1;
        for (int i = 0; i < text.length(); i += perFrame) {
            String part = text.substring(i, Math.min(text.length(), i + perFrame));
            Fx.run(() -> field.appendText(part));
            rec.hold(perFrame == 1 ? 70 : 90);
        }
    }

    /** Wählt in einer Auswahlliste (ohne Popup, das die Headless-Plattform an den Rand rücken würde). */
    <T> void choose(Node node, T value) {
        @SuppressWarnings("unchecked")
        ComboBox<T> box = (ComboBox<T>) node;
        rec.moveTo(node);
        rec.clickMark();
        Fx.run(() -> box.getSelectionModel().select(value));
        rec.hold(300);
    }

    private static void fireClick(Node target, int count) {
        Bounds local = target.getLayoutBounds();
        Point2D screen = target.localToScreen(local.getCenterX(), local.getCenterY());
        Point2D scene = target.localToScene(local.getCenterX(), local.getCenterY());
        for (var type : List.of(MouseEvent.MOUSE_PRESSED, MouseEvent.MOUSE_RELEASED, MouseEvent.MOUSE_CLICKED)) {
            MouseEvent event = new MouseEvent(target, target, type, local.getCenterX(), local.getCenterY(),
                    screen.getX(), screen.getY(), MouseButton.PRIMARY, count, false, false, false, false,
                    type == MouseEvent.MOUSE_PRESSED, false, false, false, false, true,
                    new PickResult(target, scene.getX(), scene.getY()));
            Event.fireEvent(target, event);
        }
    }

    // ---- Warten -------------------------------------------------------------------------------

    /** Wartet und filmt dabei (Fortschrittsanzeige), bis die Bedingung gilt. */
    void await(String what, BooleanSupplier condition) {
        long end = System.currentTimeMillis() + 30_000;
        while (!Fx.call(condition::getAsBoolean)) {
            if (System.currentTimeMillis() > end) {
                throw new IllegalStateException("Zeitüberschreitung: " + what + " (oberster Dialog: " + dialogTitle()
                        + ")");
            }
            rec.hold(200);
            Fx.sleep(200);
        }
        Fx.settle();
    }

    void awaitDialog(String title) {
        await("Dialog „" + title + "“", () -> {
            Stage dialog = topDialogOrNull();
            // auch mit Zugang dahinter, z. B. „TAN-Abfrage – Direktbank“ (TanTarget)
            return dialog != null && (title.equals(dialog.getTitle())
                    || String.valueOf(dialog.getTitle()).startsWith(title + " – "));
        });
        Fx.sleep(150);
        Fx.settle();
    }

    void awaitNoDialog() {
        await("alle Dialoge geschlossen", () -> topDialogOrNull() == null);
    }

    // ---- Spaltenbreiten -----------------------------------------------------------------------

    /**
     * Passt die Spalten aller sichtbaren Tabellen an ihren Inhalt an: Jede Spalte bekommt mindestens die Breite
     * ihres längsten sichtbaren Werts und ihrer Überschrift.
     */
    @SuppressWarnings("unchecked")
    void fitColumns() {
        for (Node node : all(main.getScene().getRoot(), ".combo-box")) {
            if (node instanceof ComboBox<?> box && box.getValue() != null) {
                javafx.scene.text.Text measure = new javafx.scene.text.Text(box.getConverter() != null
                        ? ((javafx.util.StringConverter<Object>) box.getConverter()).toString(box.getValue())
                        : box.getValue().toString());
                Node cell = box.lookup(".list-cell");
                if (cell instanceof Labeled labeled) {
                    measure.setFont(labeled.getFont());
                    if (labeled.getText() != null && !labeled.getText().isEmpty()) {
                        measure.setText(labeled.getText());
                    }
                }
                double width = Math.ceil(measure.getLayoutBounds().getWidth() + 50);
                if (box.getWidth() < width && width < 700) {
                    box.setMinWidth(width);
                    box.setPrefWidth(width);
                }
            }
        }
        List<Window> windows = new ArrayList<>(Window.getWindows());
        for (Window window : windows) {
            if (!window.isShowing() || window instanceof PopupWindow || window.getScene() == null) {
                continue;
            }
            for (Node node : all(window.getScene().getRoot(), ".table-view")) {
                if (node instanceof TableView<?> table && !(node instanceof TreeTableView<?>)) {
                    fit(table);
                }
            }
        }
    }

    /** Platzbedarf von Text und Grafik (prefWidth einer Zelle wäre nur die aktuelle Spaltenbreite). */
    private static double contentWidth(Labeled labeled) {
        double width = 0;
        String text = labeled.getText();
        if (text != null && !text.isEmpty()) {
            javafx.scene.text.Text measure = new javafx.scene.text.Text(text);
            measure.setFont(labeled.getFont());
            width += measure.getLayoutBounds().getWidth();
        }
        Node graphic = labeled.getGraphic();
        if (graphic != null && graphic.isVisible()) {
            width += graphic.prefWidth(-1) + (width > 0 ? labeled.getGraphicTextGap() : 0);
        }
        javafx.geometry.Insets insets = labeled.getInsets();
        return width + insets.getLeft() + insets.getRight() + 10;
    }

    private void fit(TableView<?> table) {
        table.applyCss();
        table.layout();
        Map<TableColumnBase<?, ?>, Double> needed = new HashMap<>();
        for (Node node : table.lookupAll(".table-cell")) {
            if (node instanceof TableCell<?, ?> cell && cell.getTableColumn() != null && !cell.isEmpty()
                    && cell.getTableRow() != null && cell.getTableRow().getItem() != null) {
                needed.merge(cell.getTableColumn(), contentWidth(cell), Math::max);
            }
        }
        for (Node node : table.lookupAll(".column-header")) {
            if (node instanceof javafx.scene.control.skin.TableColumnHeader header
                    && header.getTableColumn() != null && header.lookup(".label") instanceof Labeled label) {
                needed.merge(header.getTableColumn(), contentWidth(label) + 14, Math::max);
            }
        }
        boolean changed = false;
        for (TableColumn<?, ?> column : table.getVisibleLeafColumns()) {
            Double width = needed.get(column);
            if (width == null) {
                continue;
            }
            double target = Math.ceil(Math.min(MAX_COLUMN, Math.max(width, fitted.getOrDefault(column, 0.0))));
            fitted.put(column, target);
            if (Math.abs(column.getPrefWidth() - target) > 0.5 || column.getMinWidth() < target - 0.5) {
                column.setMinWidth(target);
                column.setPrefWidth(target);
                changed = true;
            }
        }
        if (changed) {
            table.requestLayout();
            table.layout();
        }
        growDialog(table);
    }

    /** Ein Dialog wird breiter und höher, bis seine Tabelle ohne Rollbalken passt (höchstens Hauptfenstergröße). */
    private void growDialog(TableView<?> table) {
        if (!(table.getScene().getWindow() instanceof Stage stage) || stage == main) {
            return;
        }
        double columns = table.getVisibleLeafColumns().stream().mapToDouble(TableColumn::getWidth).sum();
        double extraWidth = columns + 20 - table.getWidth();
        Node row = table.lookup(".table-row-cell");
        Node header = table.lookup(".column-header-background");
        double extraHeight = 0;
        if (row != null && header != null) {
            double rows = table.getItems().size() * row.getLayoutBounds().getHeight();
            extraHeight = rows + header.getLayoutBounds().getHeight() + 6 - table.getHeight();
        }
        double maxWidth = main.getScene().getWidth() - 80;
        double maxHeight = main.getScene().getHeight() - 120;
        if (extraWidth > 1) {
            stage.setWidth(Math.min(maxWidth, stage.getWidth() + extraWidth));
        }
        if (extraHeight > 1) {
            double grow = Math.min(maxHeight, stage.getHeight() + extraHeight) - stage.getHeight();
            if (grow > 1) {
                table.setMinHeight(table.getHeight() + grow);
                table.setPrefHeight(table.getHeight() + grow);
                stage.setHeight(stage.getHeight() + grow);
            }
        }
    }
}
