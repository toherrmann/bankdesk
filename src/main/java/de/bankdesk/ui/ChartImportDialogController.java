package de.bankdesk.ui;

import de.bankdesk.service.ChartImportResult;
import de.bankdesk.service.ChartOfAccountsCsv;
import de.bankdesk.service.ChartOfAccountsService;
import de.bankdesk.service.ChartOfAccountsView;
import de.bankdesk.service.ValidationException;
import javafx.beans.property.SimpleStringProperty;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.util.List;
import java.util.Optional;

/**
 * Controller für {@code fxml/chart-import-dialog.fxml}: zeigt die gelesenen Sachkonten einer CSV-Datei
 * (oder deren Fehler) und importiert sie in einen neuen oder vorhandenen Kontenplan.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class ChartImportDialogController {

    private final ChartOfAccountsService service;

    @FXML private Label fileLabel;
    @FXML private Label summaryLabel;
    @FXML private VBox errorBox;
    @FXML private ListView<String> errorList;
    @FXML private VBox targetBox;
    @FXML private RadioButton newChartRadio;
    @FXML private RadioButton existingChartRadio;
    @FXML private TextField nameField;
    @FXML private ComboBox<ChartOfAccountsView> chartBox;
    @FXML private TableView<ChartOfAccountsCsv.Entry> chartPreviewTable;
    @FXML private TableColumn<ChartOfAccountsCsv.Entry, String> numberColumn;
    @FXML private TableColumn<ChartOfAccountsCsv.Entry, String> nameColumn;
    @FXML private Label errorLabel;
    @FXML private Button importButton;

    private List<ChartOfAccountsCsv.Entry> entries = List.of();
    private ChartImportResult result;

    public ChartImportDialogController(ChartOfAccountsService service) {
        this.service = service;
    }

    @FXML
    private void initialize() {
        numberColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().number()));
        nameColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().name()));
        nameField.disableProperty().bind(newChartRadio.selectedProperty().not());
        chartBox.disableProperty().bind(existingChartRadio.selectedProperty().not());
    }

    /**
     * @param fileName Name der Datei; ohne Endung als Name des neuen Plans vorgeschlagen
     * @param charts   vorhandene Pläne
     * @param selected im Bereich gewählter Plan (in der Auswahl vorbelegt) oder {@code null}
     */
    void init(String fileName, ChartOfAccountsCsv.ParseResult parsed, List<ChartOfAccountsView> charts,
              ChartOfAccountsView selected) {
        fileLabel.setText(fileName);
        nameField.setText(fileName.replaceFirst("(?i)\\.csv$", ""));
        chartBox.getItems().setAll(charts);
        if (selected != null) {
            chartBox.setValue(selected);
        } else if (!charts.isEmpty()) {
            chartBox.setValue(charts.getFirst());
        }
        existingChartRadio.setDisable(charts.isEmpty());

        if (!parsed.valid()) {
            summaryLabel.setText(parsed.errors().size() == 1 ? "1 Fehler" : parsed.errors().size() + " Fehler");
            errorList.getItems().setAll(parsed.errors());
            show(errorBox, true);
            show(targetBox, false);
            importButton.setDisable(true);
            return;
        }
        entries = parsed.entries();
        summaryLabel.setText(entries.size() == 1 ? "1 Sachkonto gelesen" : entries.size() + " Sachkonten gelesen");
        chartPreviewTable.getItems().setAll(entries);
    }

    /** Ergebnis des Imports; leer = abgebrochen. */
    Optional<ChartImportResult> getResult() {
        return Optional.ofNullable(result);
    }

    @FXML
    private void onImport() {
        ChartOfAccountsView existing = chartBox.getValue();
        if (existingChartRadio.isSelected() && existing == null) {
            showError("Bitte einen Kontenplan wählen.");
            return;
        }
        try {
            result = existingChartRadio.isSelected()
                    ? service.importLedgerAccounts(existing.id(), null, entries)
                    : service.importLedgerAccounts(null, nameField.getText(), entries);
        } catch (ValidationException e) {
            showError(String.join("\n", e.errors()));
            return;
        }
        close();
    }

    @FXML
    private void onCancel() {
        close();
    }

    private void showError(String text) {
        errorLabel.setText(text);
        show(errorLabel, true);
    }

    private static void show(javafx.scene.Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private void close() {
        ((Stage) importButton.getScene().getWindow()).close();
    }
}
