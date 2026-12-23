package de.bankdesk.ui;

import de.bankdesk.service.LedgerAccountService;
import de.bankdesk.service.LedgerAccountSuggestion;
import javafx.event.EventHandler;
import javafx.geometry.Bounds;
import javafx.scene.control.ListCell;
import javafx.scene.control.ListView;
import javafx.scene.control.TextField;
import javafx.scene.input.KeyCode;
import javafx.scene.input.KeyEvent;
import javafx.scene.input.MouseButton;
import javafx.scene.layout.StackPane;
import javafx.stage.Popup;

import java.util.List;
import java.util.function.Function;

/**
 * Vorschlagsliste für die Eingabe eines Sachkontos: Tippt der Benutzer statt einer Nummer mindestens zwei
 * Buchstaben ({@link LedgerAccountService#isSearchText}), erscheint unter dem Feld eine Liste der Sachkonten,
 * deren Bezeichnung passt (ohne Treffer keine). Pfeil ab/auf wählt, Enter oder Klick setzt die Nummer ins Feld, Escape schließt die
 * Liste. Solange sie offen ist, gehen diese Tasten nicht an das Feld weiter: Enter committet keine Tabellenzelle
 * und löst keinen Standard-Button aus, Escape bricht keine Zellenbearbeitung ab und schließt keinen Dialog.
 * Gesucht wird im FX-Thread (nur Datenbank, wie die Anzeige der Bezeichnung während der Eingabe).
 */
public final class LedgerAccountSuggest {

    static final String STYLE_CLASS = "ledger-suggest";
    private static final Object KEY = LedgerAccountSuggest.class;
    private static final double MIN_WIDTH = 320;
    private static final double CELL_HEIGHT = 28;
    private static final int VISIBLE_ROWS = 8;

    private final TextField field;
    private final Function<String, List<LedgerAccountSuggestion>> search;
    private final Popup popup = new Popup();
    private final ListView<LedgerAccountSuggestion> list = new ListView<>();
    private final StackPane content;
    /** Escape hat die Liste geschlossen: auch das Loslassen der Taste nicht weitergeben (Zellen brechen dort ab). */
    private boolean swallowEscapeRelease;

    private LedgerAccountSuggest(TextField field, Function<String, List<LedgerAccountSuggestion>> search) {
        this.field = field;
        this.search = search;
        list.getStyleClass().add(STYLE_CLASS);
        list.setFixedCellSize(CELL_HEIGHT);
        list.setFocusTraversable(false);
        list.setCellFactory(l -> new SuggestionCell());
        // Wurzel mit „root“, damit Schrift und Farbvariablen aus bankdesk.css auch im Popup gelten
        content = new StackPane(list);
        content.getStyleClass().addAll("root", STYLE_CLASS + "-popup");
        popup.getContent().add(content);
        popup.setAutoHide(true);
        popup.setAutoFix(true);
        // Escape behandelt keyPressed: Das Popup würde es sonst selbst schließen und verbrauchen, dann käme nur das
        // Loslassen der Taste beim Feld an und bräche die Zellenbearbeitung ab.
        popup.setHideOnEscape(false);

        field.textProperty().addListener((o, old, text) -> update(text));
        field.focusedProperty().addListener((o, old, focused) -> {
            if (!focused) {
                popup.hide();
            }
        });
        field.sceneProperty().addListener((o, old, scene) -> {
            if (scene == null) {
                popup.hide();
            }
        });
        field.addEventFilter(KeyEvent.KEY_PRESSED, this::keyPressed);
        field.addEventFilter(KeyEvent.KEY_RELEASED, keyReleased());
    }

    /**
     * Hängt die Vorschlagsliste an ein Eingabefeld. Mehrfacher Aufruf für dasselbe Feld (z. B. aus
     * {@code startEdit()} einer Tabellenzelle) hängt sie nur einmal an.
     *
     * @param search Suche nach Bezeichnung, z. B. {@code text -> service.search(chartId, text)}; wird bei jeder
     *               Änderung neu aufgerufen, kann also den aktuellen Kontenplan nachsehen
     */
    public static void attach(TextField field, Function<String, List<LedgerAccountSuggestion>> search) {
        if (!field.getProperties().containsKey(KEY)) {
            field.getProperties().put(KEY, new LedgerAccountSuggest(field, search));
        }
    }

    /** Ob am Feld eine Vorschlagsliste offen ist (für Tests). */
    static boolean isShowing(TextField field) {
        return field.getProperties().get(KEY) instanceof LedgerAccountSuggest suggest && suggest.popup.isShowing();
    }

    /** Die Liste am Feld, {@code null} ohne Vorschlagsliste (für Tests). */
    static ListView<LedgerAccountSuggestion> listOf(TextField field) {
        return field.getProperties().get(KEY) instanceof LedgerAccountSuggest suggest ? suggest.list : null;
    }

    private void update(String text) {
        // nur bei Eingabe des Benutzers (Feld hat den Fokus), nicht beim Vorbelegen
        if (!LedgerAccountService.isSearchText(text) || !field.isFocused()) {
            popup.hide();
            return;
        }
        List<LedgerAccountSuggestion> found = search.apply(text);
        // ohne Treffer keine Liste
        if (found.isEmpty()) {
            popup.hide();
            return;
        }
        list.getItems().setAll(found);
        list.getSelectionModel().selectFirst();
        int rows = Math.min(VISIBLE_ROWS, found.size());
        list.setPrefHeight(rows * CELL_HEIGHT + 4);
        list.setPrefWidth(Math.max(MIN_WIDTH, field.getWidth()));
        show();
    }

    private void show() {
        if (field.getScene() == null || field.getScene().getWindow() == null) {
            return;
        }
        Bounds bounds = field.localToScreen(field.getBoundsInLocal());
        if (bounds == null) {
            return;
        }
        content.getStylesheets().setAll(field.getScene().getStylesheets());
        if (popup.isShowing()) {
            popup.setX(bounds.getMinX());
            popup.setY(bounds.getMaxY());
        } else {
            popup.show(field, bounds.getMinX(), bounds.getMaxY());
        }
    }

    private void keyPressed(KeyEvent event) {
        if (!popup.isShowing()) {
            return;
        }
        KeyCode code = event.getCode();
        switch (code) {
            case DOWN -> move(1);
            case UP -> move(-1);
            case ENTER -> choose(list.getSelectionModel().getSelectedItem());
            case ESCAPE -> {
                popup.hide();
                swallowEscapeRelease = true;
            }
            default -> {
                return;
            }
        }
        event.consume();
    }

    private EventHandler<KeyEvent> keyReleased() {
        return event -> {
            if (event.getCode() == KeyCode.ESCAPE && swallowEscapeRelease) {
                swallowEscapeRelease = false;
                event.consume();
            }
        };
    }

    private void move(int delta) {
        int size = list.getItems().size();
        int index = list.getSelectionModel().getSelectedIndex();
        int next = Math.floorMod(index + delta, size);
        list.getSelectionModel().select(next);
        list.scrollTo(next);
    }

    private void choose(LedgerAccountSuggestion suggestion) {
        popup.hide();
        if (suggestion != null) {
            field.setText(suggestion.number());
            field.positionCaret(field.getText().length());
        }
    }

    /** Zeile „4210  Miete“, bei der Suche in allen Plänen mit „(SKR03)“. */
    static String label(LedgerAccountSuggestion suggestion) {
        return suggestion.number() + "  " + suggestion.name()
                + (suggestion.chartName() == null ? "" : " (" + suggestion.chartName() + ")");
    }

    private final class SuggestionCell extends ListCell<LedgerAccountSuggestion> {

        SuggestionCell() {
            setOnMouseClicked(event -> {
                if (event.getButton() == MouseButton.PRIMARY && !isEmpty()) {
                    choose(getItem());
                }
            });
        }

        @Override
        protected void updateItem(LedgerAccountSuggestion item, boolean empty) {
            super.updateItem(item, empty);
            setText(empty || item == null ? null : label(item));
        }
    }
}
