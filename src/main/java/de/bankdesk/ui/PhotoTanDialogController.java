package de.bankdesk.ui;

import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.image.Image;
import javafx.scene.image.ImageView;
import javafx.stage.Stage;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.io.ByteArrayInputStream;
import java.util.Optional;

/**
 * Controller für {@code fxml/phototan-dialog.fxml}: zeigt die photoTAN- bzw. QR-Grafik und den
 * Hinweistext der Bank an und fragt die TAN ab.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class PhotoTanDialogController {

    @FXML private Label bankLabel;
    @FXML private Label bankDetail;
    @FXML private Label stepLabel;
    @FXML private Label challengeLabel;
    @FXML private ImageView tanImage;
    @FXML private TextField tanField;
    @FXML private Label scanHint;
    @FXML private Label errorLabel;

    private String tan;

    void init(TanTarget target, String challenge, byte[] imageData) {
        TanDialogController.showTarget(target, bankLabel, bankDetail);
        TanDialogController.showStep(target, stepLabel);
        scanHint.setText("Scanne die Grafik mit der TAN-App für „" + target.heading()
                + "“ und gib die angezeigte TAN ein.");
        challengeLabel.setText(challenge);
        Image image = new Image(new ByteArrayInputStream(imageData));
        if (image.isError()) {
            showError("Die Grafik der Bank konnte nicht angezeigt werden.");
        } else {
            tanImage.setImage(image);
        }
    }

    Optional<String> getTan() {
        return Optional.ofNullable(tan);
    }

    @FXML
    private void onConfirm() {
        String text = tanField.getText() == null ? "" : tanField.getText().trim();
        if (text.isEmpty()) {
            showError("Bitte die TAN eingeben.");
            return;
        }
        tan = text;
        close();
    }

    @FXML
    private void onCancel() {
        close();
    }

    private void showError(String message) {
        errorLabel.setText(message);
        errorLabel.setVisible(true);
        errorLabel.setManaged(true);
    }

    private void close() {
        ((Stage) tanField.getScene().getWindow()).close();
    }
}
