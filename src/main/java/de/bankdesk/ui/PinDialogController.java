package de.bankdesk.ui;

import javafx.fxml.FXML;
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
 * Controller für {@code fxml/pin-dialog.fxml}. Die PIN wird nur als char[] an den Aufrufer
 * gegeben und nirgends gespeichert. Hinweis: Das {@link PasswordField} hält den Text intern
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

    private char[] pin;

    @FXML
    private void initialize() {
        pinVisibleField.textProperty().bindBidirectional(pinField.textProperty());
        showPinToggle.selectedProperty().addListener((obs, wasShown, show) -> showPin(show));
    }

    /** @param accessLabel Bezeichnung des Zugangs, z. B. "Hausbank · BLZ 100 000 00" */
    void init(String accessLabel) {
        this.accessLabel.setText(accessLabel);
    }

    Optional<char[]> getPin() {
        return Optional.ofNullable(pin);
    }

    @FXML
    private void onConfirm() {
        String text = pinField.getText();
        if (text == null || text.isEmpty()) {
            errorLabel.setText("Bitte die PIN eingeben.");
            errorLabel.setVisible(true);
            errorLabel.setManaged(true);
            return;
        }
        pin = text.toCharArray();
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

    private void close() {
        ((Stage) pinField.getScene().getWindow()).close();
    }
}
