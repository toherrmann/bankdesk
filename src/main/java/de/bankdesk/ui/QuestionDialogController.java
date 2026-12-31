package de.bankdesk.ui;

import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

/**
 * Controller für {@code fxml/question-dialog.fxml}: Rückfrage im Layout der übrigen Dialoge (blauer Titelbalken,
 * orange Buttons), z. B. „Gesamte Umsatzhistorie neu abrufen?“ oder vor dem Löschen. Enter wählt „Ja“, Escape
 * und Schließen des Fensters „Nein“.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class QuestionDialogController {

    @FXML private Label headerLabel;
    @FXML private Label messageLabel;
    @FXML private Button yesButton;
    @FXML private Button noButton;

    private boolean yes;

    void init(String header, String message, String yesText, String noText) {
        headerLabel.setText(header);
        messageLabel.setText(message);
        yesButton.setText(yesText);
        noButton.setText(noText);
    }

    /** Enter wählt „Nein“ statt „Ja“ (Schritte, die Daten ersetzen). */
    void preferNo() {
        yesButton.setDefaultButton(false);
        noButton.setDefaultButton(true);
        noButton.requestFocus();
    }

    /** {@code true} = „Ja“ (bzw. „OK“) gewählt. */
    boolean isYes() {
        return yes;
    }

    @FXML
    private void onYes() {
        yes = true;
        close();
    }

    @FXML
    private void onNo() {
        close();
    }

    private void close() {
        ((Stage) headerLabel.getScene().getWindow()).close();
    }
}
