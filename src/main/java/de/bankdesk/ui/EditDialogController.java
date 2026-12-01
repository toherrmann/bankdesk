package de.bankdesk.ui;

import de.bankdesk.domain.BankAccess;
import de.bankdesk.service.BankAccessForm;
import de.bankdesk.service.BankAccessService;
import de.bankdesk.service.BankDirectory;
import de.bankdesk.service.BankDirectoryEntry;
import javafx.application.Platform;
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
 *
 * <p>Zur eingegebenen BLZ (oder einer eingefügten deutschen IBAN) werden Bankname und FinTS-URL aus
 * der {@link BankDirectory} vorgeschlagen. Eigene Eingaben werden nie überschrieben, nur zuvor
 * automatisch vorgeschlagene Werte.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class EditDialogController {

    private final BankAccessService service;
    private final BankDirectory directory;

    @FXML private Label titleLabel;
    @FXML private TextField nameField;
    @FXML private TextField bankCodeField;
    @FXML private Label bankHint;
    @FXML private TextField userIdField;
    @FXML private TextField fintsUrlField;
    @FXML private Label errorLabel;

    private BankAccessForm result;
    /** Zuletzt automatisch eingetragene Werte; nur diese dürfen bei einer anderen BLZ ersetzt werden. */
    private String suggestedName;
    private String suggestedUrl;

    public EditDialogController(BankAccessService service, BankDirectory directory) {
        this.service = service;
        this.directory = directory;
    }

    @FXML
    private void initialize() {
        bankCodeField.textProperty().addListener((obs, oldText, text) -> onBankCodeChanged(text));
    }

    /** Wird vom {@link DialogService} nach dem Laden der FXML-Datei aufgerufen. */
    void init(BankAccess existing) {
        if (existing == null) {
            titleLabel.setText("Neuer Bank-Zugang");
        } else {
            titleLabel.setText("Bank-Zugang bearbeiten");
            nameField.setText(existing.getName());
            userIdField.setText(existing.getUserId());
            fintsUrlField.setText(existing.getFintsUrl());
            // Zuletzt, damit der Vorschlag die vorhandenen Werte sieht und nur einen Hinweis zeigt.
            bankCodeField.setText(existing.getFormattedBankCode());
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

    // ---- Vorschlag aus der Bankliste ------------------------------------------------------

    private void onBankCodeChanged(String text) {
        var bankCodeFromIban = BankDirectory.bankCodeFromIban(text);
        if (bankCodeFromIban.isPresent()) {
            // Nicht im Listener des Feldes selbst ändern; der neue Text löst den Vorschlag erneut aus.
            String bankCode = BankAccess.formatBankCode(bankCodeFromIban.get());
            Platform.runLater(() -> bankCodeField.setText(bankCode));
            return;
        }
        String digits = text == null ? "" : text.replaceAll("\\s", "");
        if (!digits.matches("\\d{8}")) {
            showBankHint(null);
            return;
        }
        directory.findByBankCode(digits).ifPresentOrElse(this::suggest,
                () -> showBankHint("BLZ nicht in der Bankliste."));
    }

    private void suggest(BankDirectoryEntry bank) {
        String name = trim(nameField.getText());
        if (bank.name() != null && (name.isEmpty() || name.equals(suggestedName))) {
            nameField.setText(bank.name());
            suggestedName = bank.name();
        }

        String description = describe(bank);
        if (bank.fintsUrl() == null) {
            showBankHint(description + "\nFür diese Bank ist keine FinTS-URL bekannt – bitte von der Webseite "
                    + "der Bank eintragen.");
            return;
        }
        String url = trim(fintsUrlField.getText());
        if (url.isEmpty() || url.equals(suggestedUrl)) {
            fintsUrlField.setText(bank.fintsUrl());
            suggestedUrl = bank.fintsUrl();
            showBankHint(description);
        } else if (!url.equals(bank.fintsUrl())) {
            showBankHint(description + "\nLaut Bankliste: " + bank.fintsUrl());
        } else {
            showBankHint(description);
        }
    }

    private static String describe(BankDirectoryEntry bank) {
        StringBuilder text = new StringBuilder(bank.name() == null ? "Bank gefunden" : bank.name());
        if (bank.location() != null) {
            text.append(", ").append(bank.location());
        }
        if (bank.bic() != null) {
            text.append(" · BIC ").append(bank.bic());
        }
        return text.toString();
    }

    private void showBankHint(String text) {
        boolean visible = text != null;
        bankHint.setText(visible ? text : "");
        bankHint.setVisible(visible);
        bankHint.setManaged(visible);
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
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
