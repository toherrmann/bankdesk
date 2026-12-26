package de.bankdesk.ui;

import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Controller für {@code fxml/tan-dialog.fxml}: zeigt den Hinweistext der Bank und fragt die TAN ab. */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class TanDialogController {

    @FXML private Label bankLabel;
    @FXML private Label bankDetail;
    @FXML private Label stepLabel;
    @FXML private Label challengeLabel;
    @FXML private TextField tanField;
    @FXML private Label errorLabel;

    private String tan;

    void init(TanTarget target, String challenge) {
        showTarget(target, bankLabel, bankDetail);
        showStep(target, stepLabel);
        challengeLabel.setText(challenge);
    }

    /** Zugang und Zusatzzeile; ohne Zusatz bleibt die zweite Zeile weg. */
    /** Hinweis, wofür die TAN gilt (Einrichtung eines neuen Zugangs); ohne Hinweis ausgeblendet. */
    static void showStep(TanTarget target, Label step) {
        step.setText(target.step());
        step.setVisible(!target.step().isEmpty());
        step.setManaged(!target.step().isEmpty());
    }

    static void showTarget(TanTarget target, Label heading, Label detail) {
        heading.setText(target.heading());
        detail.setText(target.detail());
        detail.setVisible(!target.detail().isEmpty());
        detail.setManaged(!target.detail().isEmpty());
    }

    Optional<String> getTan() {
        return Optional.ofNullable(tan);
    }

    @FXML
    private void onConfirm() {
        String text = tanField.getText() == null ? "" : tanField.getText().trim();
        if (text.isEmpty()) {
            errorLabel.setText("Bitte die TAN eingeben.");
            errorLabel.setVisible(true);
            errorLabel.setManaged(true);
            return;
        }
        tan = text;
        close();
    }

    @FXML
    private void onCancel() {
        close();
    }

    private void close() {
        ((Stage) tanField.getScene().getWindow()).close();
    }
}
