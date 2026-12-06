package de.bankdesk.ui;

import de.bankdesk.service.ChartOfAccountsService;
import de.bankdesk.service.ChartOfAccountsView;
import de.bankdesk.service.LedgerAccountView;
import de.bankdesk.service.ValidationException;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Controller für {@code fxml/ledger-account-dialog.fxml}: Sachkonto eines Kontenplans anlegen oder bearbeiten. */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class LedgerAccountDialogController {

    private final ChartOfAccountsService service;

    @FXML private Label titleLabel;
    @FXML private Label chartLabel;
    @FXML private TextField numberField;
    @FXML private TextField nameField;
    @FXML private Label errorLabel;

    private long chartId;
    private Long ledgerAccountId;
    private Long savedId;

    public LedgerAccountDialogController(ChartOfAccountsService service) {
        this.service = service;
    }

    /** @param existing zu bearbeitendes Sachkonto oder {@code null} für ein neues */
    void init(ChartOfAccountsView chart, LedgerAccountView existing) {
        chartId = chart.id();
        chartLabel.setText("Kontenplan " + chart.name());
        if (existing != null) {
            ledgerAccountId = existing.id();
            titleLabel.setText("Sachkonto bearbeiten");
            numberField.setText(existing.number());
            nameField.setText(existing.name());
        }
    }

    /** ID des gespeicherten Sachkontos; leer = abgebrochen. */
    Optional<Long> getResult() {
        return Optional.ofNullable(savedId);
    }

    @FXML
    private void onSave() {
        try {
            savedId = service.saveLedgerAccount(chartId, ledgerAccountId, numberField.getText(), nameField.getText());
        } catch (ValidationException e) {
            errorLabel.setText(String.join("\n", e.errors()));
            errorLabel.setVisible(true);
            errorLabel.setManaged(true);
            return;
        }
        close();
    }

    @FXML
    private void onCancel() {
        close();
    }

    private void close() {
        ((Stage) numberField.getScene().getWindow()).close();
    }
}
