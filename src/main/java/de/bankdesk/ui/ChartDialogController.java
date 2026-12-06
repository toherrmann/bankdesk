package de.bankdesk.ui;

import de.bankdesk.service.ChartOfAccountsService;
import de.bankdesk.service.ChartOfAccountsView;
import de.bankdesk.service.ValidationException;
import javafx.fxml.FXML;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.Stage;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.Optional;

/** Controller für {@code fxml/chart-dialog.fxml}: Kontenplan anlegen oder umbenennen. */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class ChartDialogController {

    private final ChartOfAccountsService service;

    @FXML private Label titleLabel;
    @FXML private TextField nameField;
    @FXML private Label errorLabel;

    private Long chartId;
    private Long savedId;

    public ChartDialogController(ChartOfAccountsService service) {
        this.service = service;
    }

    /** @param existing zu bearbeitender Plan oder {@code null} für einen neuen */
    void init(ChartOfAccountsView existing) {
        if (existing != null) {
            chartId = existing.id();
            titleLabel.setText("Kontenplan umbenennen");
            nameField.setText(existing.name());
        }
    }

    /** ID des gespeicherten Plans; leer = abgebrochen. */
    Optional<Long> getResult() {
        return Optional.ofNullable(savedId);
    }

    @FXML
    private void onSave() {
        try {
            savedId = service.saveChart(chartId, nameField.getText());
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
        ((Stage) nameField.getScene().getWindow()).close();
    }
}
