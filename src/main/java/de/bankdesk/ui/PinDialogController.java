package de.bankdesk.ui;

import de.bankdesk.service.PinEntry;
import javafx.fxml.FXML;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.control.Tooltip;
import javafx.stage.Stage;
import org.kordamp.ikonli.javafx.FontIcon;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Controller für {@code fxml/pin-dialog.fxml}. Die PIN geht als char[] an den Aufrufer, zusammen mit
 * der Wahl „PIN speichern“ (gespeichert wird erst, wenn die Bank sie angenommen hat). Hinweis: Das {@link PasswordField} hält den Text intern
 * als String, ein vollständiges Überschreiben im Speicher ist damit nicht garantiert. Das gilt
 * ebenso für das sichtbare {@link TextField}, das sich per "Auge" einblenden lässt; beide Felder
 * teilen sich denselben Text und werden beim Schließen geleert. Vorgabe ist immer verdeckt.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class PinDialogController {

    @FXML private Label accessLabel;
    @FXML private PasswordField pinField;
    @FXML private TextField pinVisibleField;
    @FXML private ToggleButton showPinToggle;
    @FXML private FontIcon showPinIcon;
    @FXML private Tooltip showPinTooltip;
    @FXML private Label errorLabel;
    @FXML private CheckBox savePinBox;
    @FXML private Label storageHint;

    private PinEntry entry;

    @FXML
    private void initialize() {
        pinVisibleField.textProperty().bindBidirectional(pinField.textProperty());
        showPinToggle.selectedProperty().addListener((obs, wasShown, show) -> showPin(show));
    }

    /** @param accessLabel Bezeichnung des Zugangs, z. B. "Hausbank · BLZ 100 000 00" */
    void init(String accessLabel) {
        init(accessLabel, null, false);
    }

    /**
     * @param hint    Hinweis über der Eingabe, z. B. dass die gespeicherte PIN abgelehnt wurde, oder {@code null}
     * @param canSave Schlüsselbund vorhanden: Auswahl „PIN speichern“ zeigen (Vorgabe an)
     */
    void init(String accessLabel, String hint, boolean canSave) {
        this.accessLabel.setText(accessLabel);
        if (hint != null && !hint.isBlank()) {
            showError(hint);
        }
        savePinBox.setSelected(canSave);
        savePinBox.setVisible(canSave);
        savePinBox.setManaged(canSave);
        storageHint.setText(canSave
                ? "Gespeichert wird die PIN nur im Schlüsselbund des Systems und erst, wenn die Bank sie "
                        + "angenommen hat. Die TAN wird nie gespeichert."
                : "Die PIN bleibt nur im Arbeitsspeicher und wird nicht gespeichert.");
    }

    Optional<PinEntry> getEntry() {
        return Optional.ofNullable(entry);
    }

    @FXML
    private void onConfirm() {
        String text = pinField.getText();
        if (text == null || text.isEmpty()) {
            showError("Bitte die PIN eingeben.");
            return;
        }
        entry = new PinEntry(text.toCharArray(), savePinBox.isSelected());
        pinField.clear();
        close();
    }

    @FXML
    private void onCancel() {
        pinField.clear();
        close();
    }

    /** Schaltet zwischen verdeckter und sichtbarer Eingabe um; Fokus und Cursor bleiben in der Eingabe. */
    private void showPin(boolean show) {
        TextField active = show ? pinVisibleField : pinField;
        TextField inactive = show ? pinField : pinVisibleField;
        inactive.setVisible(false);
        inactive.setManaged(false);
        active.setVisible(true);
        active.setManaged(true);
        showPinIcon.setIconLiteral(show ? "fas-eye-slash" : "fas-eye");
        showPinTooltip.setText(show ? "PIN verbergen" : "PIN anzeigen");
        active.requestFocus();
        active.positionCaret(active.getText() == null ? 0 : active.getText().length());
    }

    private void showError(String text) {
        errorLabel.setText(text);
        errorLabel.setVisible(true);
        errorLabel.setManaged(true);
    }

    private void close() {
        ((Stage) pinField.getScene().getWindow()).close();
    }
}
