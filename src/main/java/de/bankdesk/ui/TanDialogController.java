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

    @FXML private Label challengeLabel;
    @FXML private TextField tanField;
    @FXML private Label errorLabel;

    private String tan;

    void init(String challenge) {
        challengeLabel.setText(challenge);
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
