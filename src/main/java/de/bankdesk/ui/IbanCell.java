package de.bankdesk.ui;

import de.bankdesk.domain.Ibans;
import javafx.geometry.Pos;
import javafx.scene.control.Button;
import javafx.scene.control.ContentDisplay;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.Tooltip;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.Priority;
import javafx.scene.layout.Region;
import org.kordamp.ikonli.javafx.FontIcon;

import java.util.function.Consumer;

/**
 * Tabellenzelle mit formatierter IBAN und einem Button daneben, der sie in die Zwischenablage kopiert.
 * Kopiert wird die IBAN ohne Leerzeichen, so wie Online-Banking-Formulare sie erwarten; andere Kennungen
 * (PSD2-Konten ohne IBAN, z. B. die E-Mail-Adresse bei PayPal) bleiben unverändert. {@code onCopied}
 * bekommt sie danach (für den Hinweis in der Statusleiste).
 */
class IbanCell<S> extends TableCell<S, String> {

    private final Label text = new Label();
    private final Button copyButton = new Button(null, new FontIcon("fas-copy"));
    private final HBox box;

    IbanCell(Consumer<String> onCopied) {
        // eigene Klasse: Ein Label in der Zelle erbt nicht die Textfarbe der Zelle (weiß in markierter Zeile)
        text.getStyleClass().add("iban-text");
        copyButton.getStyleClass().addAll("secondary", "copy-button");
        copyButton.setTooltip(new Tooltip("IBAN kopieren"));
        copyButton.setFocusTraversable(false);
        copyButton.setOnAction(e -> {
            String iban = Ibans.normalizeIdentifier(getItem());
            ClipboardContent content = new ClipboardContent();
            content.putString(iban);
            Clipboard.getSystemClipboard().setContent(content);
            onCopied.accept(iban);
        });
        Region spacer = new Region();
        HBox.setHgrow(spacer, Priority.ALWAYS);
        box = new HBox(8, text, spacer, copyButton);
        box.setAlignment(Pos.CENTER_LEFT);
        setContentDisplay(ContentDisplay.GRAPHIC_ONLY);
    }

    @Override
    protected void updateItem(String iban, boolean empty) {
        super.updateItem(iban, empty);
        if (empty || iban == null || iban.isBlank()) {
            setGraphic(null);
        } else {
            text.setText(Ibans.formatIdentifier(iban));
            setGraphic(box);
        }
    }
}
