package de.bankdesk.ui;

import de.bankdesk.domain.BankAccess;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Controller für {@code fxml/edit-dialog.fxml}: Bank-Zugang anlegen oder bearbeiten. */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class EditDialogController {

    @FXML private Label titleLabel;
    @FXML private TextField nameField;
    @FXML private TextField bankCodeField;
    @FXML private TextField userIdField;
    @FXML private TextField fintsUrlField;
    @FXML private Label errorLabel;

    private BankAccess existing;
    private BankAccess result;

    /** Wird vom {@link DialogService} nach dem Laden der FXML-Datei aufgerufen. */
    void init(BankAccess existing) {
        this.existing = existing;
        if (existing == null) {
            titleLabel.setText("Neuer Bank-Zugang");
        } else {
            titleLabel.setText("Bank-Zugang bearbeiten");
            nameField.setText(existing.getName());
            bankCodeField.setText(existing.getFormattedBankCode());
            userIdField.setText(existing.getUserId());
            fintsUrlField.setText(existing.getFintsUrl());
        }
    }

    Optional<BankAccess> getResult() {
        return Optional.ofNullable(result);
    }

    @FXML
    private void onSave() {
        String name = nameField.getText().trim();
        String bankCode = bankCodeField.getText().replaceAll("\\s", "");
        String userId = userIdField.getText().trim();
        String fintsUrl = fintsUrlField.getText().trim();

        if (name.isEmpty()) {
            showError("Bitte einen Namen eingeben.");
        } else if (!bankCode.matches("\\d{8}")) {
            showError("Die BLZ muss aus genau 8 Ziffern bestehen.");
        } else if (userId.isEmpty()) {
            showError("Bitte die Benutzerkennung eingeben.");
        } else if (!fintsUrl.startsWith("https://")) {
            showError("Die FinTS-URL muss mit https:// beginnen.");
        } else {
            BankAccess target = existing != null ? existing : new BankAccess();
            target.setName(name);
            target.setBankCode(bankCode);
            target.setUserId(userId);
            target.setFintsUrl(fintsUrl);
            result = target;
            close();
        }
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
        ((Stage) nameField.getScene().getWindow()).close();
    }
}
