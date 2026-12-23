package de.bankdesk.ui;

import javafx.beans.property.StringProperty;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.input.KeyCode;
import javafx.scene.layout.HBox;
import javafx.scene.layout.StackPane;
import org.kordamp.ikonli.javafx.FontIcon;

/**
 * Suchfeld für Filterleisten: Lupe vor dem Feld, rechts im Feld ein Button mit „x“, der die Eingabe löscht (nur
 * sichtbar, solange etwas eingegeben ist). Escape im Feld löscht ebenfalls. In FXML als {@code <SearchField>}
 * nutzbar; Aussehen über die Style-Klassen {@code search-field}, {@code search-icon} und {@code search-clear}.
 */
public class SearchField extends HBox {

    static final String CLEAR_TOOLTIP = "Suche löschen";

    private final TextField field = new TextField();
    private final Button clearButton = new Button();

    public SearchField() {
        getStyleClass().add("search-field");
        setAlignment(Pos.CENTER_LEFT);
        setSpacing(8);

        FontIcon lupe = new FontIcon("fas-search");
        lupe.getStyleClass().add("search-icon");

        clearButton.setGraphic(new FontIcon("fas-times"));
        clearButton.getStyleClass().add("search-clear");
        clearButton.setTooltip(new Tooltip(CLEAR_TOOLTIP));
        clearButton.setFocusTraversable(false);
        clearButton.visibleProperty().bind(field.textProperty().isNotEmpty());
        clearButton.setOnAction(e -> clear());
        field.setOnKeyPressed(e -> {
            if (e.getCode() == KeyCode.ESCAPE && !field.getText().isEmpty()) {
                clear();
                e.consume();
            }
        });

        StackPane box = new StackPane(field, clearButton);
        StackPane.setAlignment(clearButton, Pos.CENTER_RIGHT);
        getChildren().addAll(lupe, box);
    }

    /** Löscht die Eingabe und setzt damit die Suche zurück; das Feld behält den Fokus. */
    public void clear() {
        field.clear();
        field.requestFocus();
    }

    public final StringProperty textProperty() {
        return field.textProperty();
    }

    public final String getText() {
        return field.getText();
    }

    public final void setText(String text) {
        field.setText(text);
    }

    public final String getPromptText() {
        return field.getPromptText();
    }

    public final void setPromptText(String promptText) {
        field.setPromptText(promptText);
    }

    public final int getPrefColumnCount() {
        return field.getPrefColumnCount();
    }

    public final void setPrefColumnCount(int columns) {
        field.setPrefColumnCount(columns);
    }

    /** Das Eingabefeld (für Tests und Fokus). */
    TextField getTextField() {
        return field;
    }

    /** Der Button zum Löschen (für Tests). */
    Button getClearButton() {
        return clearButton;
    }
}
