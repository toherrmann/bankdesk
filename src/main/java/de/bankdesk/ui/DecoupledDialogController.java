package de.bankdesk.ui;

import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.stage.Stage;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

/**
 * Controller für {@code fxml/decoupled-dialog.fxml}: Freigabe in der Banking-App (pushTAN, BestSign …). Zeigt
 * Zugang und Verfahren wie der TAN-Dialog und den Text der Bank; nach „Freigegeben“ fragt hbci4j den Status ab.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class DecoupledDialogController {

    @FXML private Label bankLabel;
    @FXML private Label bankDetail;
    @FXML private Label stepLabel;
    @FXML private Label challengeLabel;
    @FXML private Label confirmHint;

    private boolean confirmed;

    void init(TanTarget target, String message) {
        TanDialogController.showTarget(target, bankLabel, bankDetail);
        TanDialogController.showStep(target, stepLabel);
        challengeLabel.setText(message);
        confirmHint.setText("Gib den Auftrag in der App für „" + target.heading() + "“ frei und klicke danach auf "
                + "„Freigegeben“. BankDesk fragt dann bei der Bank nach, ob die Freigabe angekommen ist.");
    }

    /** {@code true} = der Benutzer hat „Freigegeben“ geklickt. */
    boolean isConfirmed() {
        return confirmed;
    }

    @FXML
    private void onConfirm() {
        confirmed = true;
        close();
    }

    @FXML
    private void onCancel() {
        close();
    }

    private void close() {
        ((Stage) bankLabel.getScene().getWindow()).close();
    }
}
