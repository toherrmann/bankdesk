package de.bankdesk.ui;

import de.bankdesk.bank.BankJobs;
import de.bankdesk.domain.Amounts;
import de.bankdesk.domain.Ibans;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.TransferForm;
import de.bankdesk.service.TransferPreview;
import de.bankdesk.service.TransferService;
import de.bankdesk.service.ValidationException;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.util.converter.LocalDateStringConverter;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Controller für {@code fxml/transfer-dialog.fxml}. Schritt 1 erfasst die Daten, die der
 * {@link TransferService} prüft; Schritt 2 zeigt alle Daten zur Bestätigung. Das Ergebnis ist der
 * bestätigte Auftrag; gesendet wird er vom Aufrufer (PIN, Empfängerprüfung, TAN).
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class TransferDialogController {

    private final TransferService service;

    @FXML private VBox formPane;
    @FXML private VBox confirmPane;
    @FXML private ComboBox<AccountView> accountBox;
    @FXML private Label accountHint;
    @FXML private CheckBox instantCheck;
    @FXML private TextField recipientNameField;
    @FXML private TextField ibanField;
    @FXML private Label ibanHint;
    @FXML private TextField bicField;
    @FXML private TextField amountField;
    @FXML private DatePicker executionDatePicker;
    @FXML private TextField purposeField;
    @FXML private Label purposeHint;
    @FXML private Label errorLabel;

    @FXML private Label confirmAmount;
    @FXML private Label confirmRecipient;
    @FXML private Label confirmIban;
    @FXML private Label confirmBic;
    @FXML private Label confirmPurpose;
    @FXML private Label confirmDate;
    @FXML private Label confirmSource;

    @FXML private Button backButton;
    @FXML private Button nextButton;
    @FXML private Button confirmButton;

    private TransferPreview preview;
    private TransferPreview result;

    public TransferDialogController(TransferService service) {
        this.service = service;
    }

    @FXML
    private void initialize() {
        ibanField.textProperty().addListener((o, a, text) -> updateIbanHint(text));
        purposeField.textProperty().addListener((o, a, text) ->
                purposeHint.setText((text == null ? 0 : text.length()) + " / 140 Zeichen"));
        executionDatePicker.setConverter(new LocalDateStringConverter(BookingsController.DATE, BookingsController.DATE));
        accountBox.valueProperty().addListener((o, old, account) -> updateAccount(account));
        // Echtzeit gibt es nur ohne Termin
        executionDatePicker.disableProperty().bind(instantCheck.selectedProperty());
        instantCheck.disableProperty().bind(executionDatePicker.valueProperty().isNotNull());
        updateAccount(null);
    }

    /**
     * Freigaben des Kontos laut Bank: ohne Überweisungsrecht Hinweis und „Weiter“ gesperrt; die Echtzeit-Option
     * und der Termin nur, wenn freigeschaltet oder unbekannt (siehe {@link AccountView#allows}).
     */
    private void updateAccount(AccountView account) {
        boolean transfer = account == null || account.allows(BankJobs.TRANSFER);
        accountHint.setText(transfer ? "" : TransferService.NO_TRANSFER);
        show(accountHint, !transfer);
        nextButton.setDisable(!transfer);
        boolean instant = account != null && transfer && account.allows(BankJobs.INSTANT_TRANSFER);
        if (!instant) {
            instantCheck.setSelected(false);
        }
        show(instantCheck, instant);
        // Termin nur, wenn die Bank Terminüberweisungen (HKCSE) erlaubt oder es unbekannt ist
        boolean scheduled = account == null || account.allows(BankJobs.SCHEDULED_TRANSFER);
        if (!scheduled) {
            executionDatePicker.setValue(null);
        }
        show(executionDatePicker.getParent(), scheduled);
    }

    /** Wird vom {@link DialogService} nach dem Laden aufgerufen. */
    void init(List<AccountView> accounts, Long preselectedAccountId) {
        accountBox.getItems().setAll(accounts);
        accounts.stream()
                .filter(a -> preselectedAccountId != null && a.id() == preselectedAccountId)
                .findFirst()
                .or(() -> accounts.stream().findFirst())
                .ifPresent(a -> accountBox.getSelectionModel().select(a));
    }

    Optional<TransferPreview> getResult() {
        return Optional.ofNullable(result);
    }

    @FXML
    private void onNext() {
        AccountView account = accountBox.getValue();
        TransferForm form = new TransferForm(account == null ? null : account.id(), recipientNameField.getText(),
                ibanField.getText(), bicField.getText(), amountField.getText(), purposeField.getText(),
                executionDatePicker.getValue(), instantCheck.isSelected());
        try {
            preview = service.prepare(form);
        } catch (ValidationException e) {
            errorLabel.setText(String.join("\n", e.errors()));
            show(errorLabel, true);
            return;
        }
        show(errorLabel, false);

        confirmAmount.setText(Amounts.format(preview.amount(), preview.currency()));
        confirmRecipient.setText(preview.recipientName());
        confirmIban.setText(Ibans.format(preview.recipientIban()));
        confirmBic.setText(preview.recipientBic() == null ? "–" : preview.recipientBic());
        confirmPurpose.setText(preview.purpose() == null || preview.purpose().isBlank() ? "–" : preview.purpose());
        confirmDate.setText(preview.instant() ? "Echtzeit – sofort und unwiderruflich"
                : preview.executionDate() == null ? "sofort"
                : BookingsController.DATE.format(preview.executionDate()) + " (Terminüberweisung)");
        confirmDate.getStyleClass().remove("confirm-instant");
        if (preview.instant()) {
            confirmDate.getStyleClass().add("confirm-instant");
        }
        confirmButton.setText(preview.instant() ? "Echtzeitüberweisung freigeben" : "Überweisung freigeben");
        confirmSource.setText(preview.accountName() + " · " + Ibans.format(preview.sourceIban())
                + " (" + preview.ownerName() + ")");
        showStep(true);
    }

    @FXML
    private void onBack() {
        preview = null;
        showStep(false);
    }

    @FXML
    private void onConfirm() {
        result = preview;
        close();
    }

    @FXML
    private void onCancel() {
        result = null;
        close();
    }

    private void updateIbanHint(String text) {
        String iban = Ibans.normalize(text);
        ibanHint.getStyleClass().removeAll("error-text", "ok-text");
        if (iban.isEmpty()) {
            ibanHint.setText("");
        } else if (Ibans.isValid(iban)) {
            ibanHint.setText("✓ IBAN gültig");
            ibanHint.getStyleClass().add("ok-text");
        } else if (iban.length() >= 15) {
            ibanHint.setText("Prüfziffer oder Länge stimmt nicht");
            ibanHint.getStyleClass().add("error-text");
        } else {
            ibanHint.setText("");
        }
    }

    private void showStep(boolean confirm) {
        show(formPane, !confirm);
        show(confirmPane, confirm);
        show(backButton, confirm);
        show(nextButton, !confirm);
        show(confirmButton, confirm);
        nextButton.setDefaultButton(!confirm);
        // Freigabe bewusst nicht per Enter, damit nicht versehentlich bestätigt wird.
        (confirm ? confirmButton : recipientNameField).requestFocus();
    }

    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private void close() {
        ((Stage) accountBox.getScene().getWindow()).close();
    }
}
