package de.bankdesk.ui;

import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.stage.Stage;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.Optional;

/**
 * Controller für {@code fxml/pin-dialog.fxml}. Die PIN wird nur als char[] an den Aufrufer
 * gegeben und nirgends gespeichert. Hinweis: Das {@link PasswordField} hält den Text intern
 * als String, ein vollständiges Überschreiben im Speicher ist damit nicht garantiert.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class PinDialogController {

    @FXML private Label accessLabel;
    @FXML private PasswordField pinField;
    @FXML private Label errorLabel;

    private char[] pin;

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

    private void close() {
        ((Stage) pinField.getScene().getWindow()).close();
    }
}
