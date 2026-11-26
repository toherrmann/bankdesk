package de.bankdesk.ui;

import de.bankdesk.domain.BankAccess;
import de.bankdesk.service.BankAccessForm;
import de.bankdesk.service.BankAccessService;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Controller für {@code fxml/edit-dialog.fxml}: Bank-Zugang anlegen oder bearbeiten. Liefert die
 * Eingaben als {@link BankAccessForm}; geprüft wird im {@link BankAccessService}, gespeichert
 * vom Aufrufer. Die angezeigte Entität wird nicht verändert.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class EditDialogController {

    private final BankAccessService service;

    @FXML private Label titleLabel;
    @FXML private TextField nameField;
    @FXML private TextField bankCodeField;
    @FXML private TextField userIdField;
    @FXML private TextField fintsUrlField;
    @FXML private Label errorLabel;

    private BankAccessForm result;

    public EditDialogController(BankAccessService service) {
        this.service = service;
    }

    /** Wird vom {@link DialogService} nach dem Laden der FXML-Datei aufgerufen. */
    void init(BankAccess existing) {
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

    Optional<BankAccessForm> getResult() {
        return Optional.ofNullable(result);
    }

    @FXML
    private void onSave() {
        BankAccessForm form = new BankAccessForm(nameField.getText(), bankCodeField.getText(),
                userIdField.getText(), fintsUrlField.getText());
        List<String> errors = service.validate(form);
        if (!errors.isEmpty()) {
            showError(String.join("\n", errors));
            return;
        }
        result = form;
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
        ((Stage) nameField.getScene().getWindow()).close();
    }
}
