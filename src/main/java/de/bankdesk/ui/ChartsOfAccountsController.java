package de.bankdesk.ui;

import de.bankdesk.service.ChartOfAccountsCsv;
import de.bankdesk.service.ChartOfAccountsService;
import de.bankdesk.service.ChartOfAccountsView;
import de.bankdesk.service.LedgerAccountFilter;
import de.bankdesk.service.LedgerAccountView;
import javafx.application.Platform;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.Dragboard;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.BorderPane;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import org.springframework.stereotype.Component;

import java.io.File;
import java.nio.file.Path;
import java.util.List;

/**
 * Controller für {@code fxml/chartsofaccounts.fxml} (Bereich "Kontenpläne"): Kontenpläne und ihre Sachkonten
 * pflegen. Anlegen und Bearbeiten über Dialoge ({@link DialogService}), die selbst speichern; Import aus einer
 * CSV-Datei per Button oder Drag &amp; Drop. Enthält keine Fachlogik.
 */
@Component
public class ChartsOfAccountsController {

    private final ChartOfAccountsService service;
    private final DialogService dialogs;
    private final StatusInfo statusInfo;

    private final ObservableList<ChartOfAccountsView> charts = FXCollections.observableArrayList();
    private final ObservableList<LedgerAccountView> ledgerAccounts = FXCollections.observableArrayList();
    /** Sachkonten des Plans nach dem Suchfeld. */
    private final FilteredList<LedgerAccountView> filteredLedgerAccounts = new FilteredList<>(ledgerAccounts);
    private Runnable onDataChanged = () -> { };

    @FXML private BorderPane root;
    @FXML private TableView<ChartOfAccountsView> chartTable;
    @FXML private TableColumn<ChartOfAccountsView, String> chartNameColumn;
    @FXML private TableColumn<ChartOfAccountsView, Long> chartCountColumn;
    @FXML private Label chartTitle;
    @FXML private Label chartSubtitle;
    @FXML private TableView<LedgerAccountView> ledgerTable;
    @FXML private TableColumn<LedgerAccountView, String> numberColumn;
    @FXML private TableColumn<LedgerAccountView, String> ledgerNameColumn;
    @FXML private Label ledgerPlaceholder;
    @FXML private Label countLabel;
    @FXML private SearchField ledgerSearch;
    @FXML private Button renameChartButton;
    @FXML private Button deleteChartButton;
    @FXML private Button newLedgerButton;
    @FXML private Button editLedgerButton;
    @FXML private Button deleteLedgerButton;

    public ChartsOfAccountsController(ChartOfAccountsService service, DialogService dialogs, StatusInfo statusInfo) {
        this.service = service;
        this.dialogs = dialogs;
        this.statusInfo = statusInfo;
    }

    /** Pläne oder Sachkonten haben sich geändert (Konten und Umsätze neu laden). */
    void setOnDataChanged(Runnable onDataChanged) {
        this.onDataChanged = onDataChanged;
    }

    @FXML
    private void initialize() {
        chartNameColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().name()));
        chartCountColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().ledgerAccountCount()));
        chartCountColumn.setCellFactory(c -> new TableCell<>() {
            @Override
            protected void updateItem(Long count, boolean empty) {
                super.updateItem(count, empty);
                setText(empty || count == null ? null : count.toString());
                getStyleClass().remove("amount");
                if (!empty) {
                    getStyleClass().add("amount");
                }
            }
        });
        chartTable.setItems(charts);
        chartTable.getSelectionModel().selectedItemProperty().addListener((o, old, chart) -> showChart(chart));

        numberColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().number()));
        ledgerNameColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().name()));
        SortedList<LedgerAccountView> sorted = new SortedList<>(filteredLedgerAccounts);
        sorted.comparatorProperty().bind(ledgerTable.comparatorProperty());
        ledgerTable.setItems(sorted);
        // Suchfeld: filtert ab zwei Zeichen, „x“ setzt zurück; gilt auch nach Wechsel des Plans
        ledgerSearch.textProperty().addListener((o, old, text) -> applyLedgerFilter());
        ledgerTable.setRowFactory(t -> {
            TableRow<LedgerAccountView> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) {
                    onEditLedgerAccount();
                }
            });
            return row;
        });

        var noChart = chartTable.getSelectionModel().selectedItemProperty().isNull();
        var noLedger = ledgerTable.getSelectionModel().selectedItemProperty().isNull();
        renameChartButton.disableProperty().bind(noChart);
        deleteChartButton.disableProperty().bind(noChart);
        newLedgerButton.disableProperty().bind(noChart);
        editLedgerButton.disableProperty().bind(noLedger);
        deleteLedgerButton.disableProperty().bind(noLedger);

        setUpDragAndDrop();
        reload(null);
    }

    /** Lädt die Pläne neu und wählt den mit der ID aus (sonst den bisher gewählten, falls vorhanden). */
    void reload(Long selectChartId) {
        ChartOfAccountsView selected = selectedChart();
        Long select = selectChartId != null ? selectChartId : selected == null ? null : selected.id();
        charts.setAll(service.charts());
        countLabel.setText(charts.size() == 1 ? "1 Kontenplan" : charts.size() + " Kontenpläne");
        chartTable.getSelectionModel().clearSelection();
        charts.stream().filter(c -> select != null && c.id() == select).findFirst()
                .ifPresent(c -> chartTable.getSelectionModel().select(c));
        showChart(selectedChart());
    }

    // ---- Aktionen -------------------------------------------------------------------------

    @FXML
    private void onNewChart() {
        dialogs.editChart(window(), null).ifPresent(id -> changed(id));
    }

    @FXML
    private void onRenameChart() {
        ChartOfAccountsView chart = selectedChart();
        if (chart != null) {
            dialogs.editChart(window(), chart).ifPresent(id -> changed(id));
        }
    }

    @FXML
    private void onDeleteChart() {
        ChartOfAccountsView chart = selectedChart();
        if (chart == null) {
            return;
        }
        String count = chart.ledgerAccountCount() == 1 ? "1 Sachkonto" : chart.ledgerAccountCount() + " Sachkonten";
        boolean confirmed = dialogs.confirm(window(), "Kontenplan löschen", "Kontenplan löschen?",
                "Der Kontenplan „" + chart.name() + "“ wird mit " + count + " gelöscht. Bankkonten mit diesem "
                        + "Kontenplan verlieren die Zuordnung; die Kontonummern an den Umsätzen bleiben erhalten.");
        if (confirmed) {
            service.deleteChart(chart.id());
            chartTable.getSelectionModel().clearSelection();
            changed(null);
        }
    }

    @FXML
    private void onNewLedgerAccount() {
        ChartOfAccountsView chart = selectedChart();
        if (chart != null) {
            dialogs.editLedgerAccount(window(), chart, null).ifPresent(id -> changed(chart.id(), id));
        }
    }

    @FXML
    private void onEditLedgerAccount() {
        ChartOfAccountsView chart = selectedChart();
        LedgerAccountView ledger = ledgerTable.getSelectionModel().getSelectedItem();
        if (chart != null && ledger != null) {
            dialogs.editLedgerAccount(window(), chart, ledger).ifPresent(id -> changed(chart.id(), id));
        }
    }

    @FXML
    private void onDeleteLedgerAccount() {
        ChartOfAccountsView chart = selectedChart();
        LedgerAccountView ledger = ledgerTable.getSelectionModel().getSelectedItem();
        if (chart == null || ledger == null) {
            return;
        }
        boolean confirmed = dialogs.confirm(window(), "Sachkonto löschen", "Sachkonto löschen?",
                "Das Sachkonto " + ledger.number() + " „" + ledger.name() + "“ wird aus dem Kontenplan „"
                        + chart.name() + "“ gelöscht. Umsätze behalten die Kontonummer, zeigen aber keine "
                        + "Bezeichnung mehr.");
        if (confirmed) {
            service.deleteLedgerAccount(ledger.id());
            changed(chart.id());
        }
    }

    @FXML
    private void onImport() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Kontenplan importieren");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV-Dateien (*.csv)", "*.csv", "*.CSV"));
        File file = chooser.showOpenDialog(window());
        if (file != null) {
            importFile(file.toPath());
        }
    }

    /** Liest die CSV-Datei und öffnet den Import-Dialog (Button und Drag & Drop). */
    void importFile(Path file) {
        ChartOfAccountsCsv.ParseResult parsed = service.readCsv(file);
        dialogs.importChart(window(), file.getFileName().toString(), parsed, List.copyOf(charts), selectedChart())
                .ifPresent(result -> {
                    changed(result.chartId());
                    statusInfo.show("Import abgeschlossen", "Kontenplan „" + result.chartName() + "“: "
                            + result.created() + " Sachkonten neu, " + result.updated() + " aktualisiert.");
                });
    }

    /** Eine CSV-Datei, die auf den Bereich gezogen wird, startet den Import. */
    private void setUpDragAndDrop() {
        root.setOnDragOver(e -> {
            if (csvFile(e.getDragboard()) != null) {
                e.acceptTransferModes(TransferMode.COPY);
                if (!root.getStyleClass().contains("drop-target")) {
                    root.getStyleClass().add("drop-target");
                }
            }
            e.consume();
        });
        root.setOnDragExited(e -> root.getStyleClass().remove("drop-target"));
        root.setOnDragDropped(e -> {
            File file = csvFile(e.getDragboard());
            e.setDropCompleted(file != null);
            e.consume();
            root.getStyleClass().remove("drop-target");
            if (file != null) {
                // Erst nach dem Ende von Drag & Drop den (modalen) Dialog öffnen
                Platform.runLater(() -> importFile(file.toPath()));
            }
        });
    }

    /** Genau eine Datei mit Endung .csv, sonst {@code null}. */
    static File csvFile(Dragboard dragboard) {
        if (!dragboard.hasFiles() || dragboard.getFiles().size() != 1) {
            return null;
        }
        File file = dragboard.getFiles().getFirst();
        return file.getName().toLowerCase().endsWith(".csv") ? file : null;
    }

    // ---- Hilfsmethoden --------------------------------------------------------------------

    private void changed(Long chartId) {
        reload(chartId);
        onDataChanged.run();
    }

    private void changed(long chartId, long ledgerAccountId) {
        changed(chartId);
        ledgerAccounts.stream().filter(l -> l.id() == ledgerAccountId).findFirst().ifPresent(l -> {
            // gespeichertes Sachkonto passt nicht zur Suche: Suche zurücksetzen, damit es sichtbar ist
            if (!filteredLedgerAccounts.contains(l)) {
                ledgerSearch.setText("");
            }
            ledgerTable.getSelectionModel().select(l);
            ledgerTable.scrollTo(l);
        });
    }

    private void showChart(ChartOfAccountsView chart) {
        if (chart == null) {
            chartTitle.setText("Kein Kontenplan gewählt");
            chartSubtitle.setText("Links einen Kontenplan auswählen oder einen neuen anlegen.");
            ledgerPlaceholder.setText("Links einen Kontenplan auswählen");
            ledgerAccounts.clear();
            return;
        }
        chartTitle.setText(chart.name());
        ledgerAccounts.setAll(service.ledgerAccounts(chart.id()));
        applyLedgerFilter();
    }

    /** Wendet das Suchfeld auf die Sachkonten an und passt Untertitel und Platzhalter an. */
    private void applyLedgerFilter() {
        LedgerAccountFilter filter = LedgerAccountFilter.of(ledgerSearch.getText());
        filteredLedgerAccounts.setPredicate(filter.active() ? filter : null);
        ChartOfAccountsView chart = selectedChart();
        if (chart == null) {
            return;
        }
        int total = ledgerAccounts.size();
        String count = total == 1 ? "1 Sachkonto" : total + " Sachkonten";
        if (filter.active()) {
            chartSubtitle.setText(filteredLedgerAccounts.size() + " von " + count);
            ledgerPlaceholder.setText(total == 0
                    ? "Noch keine Sachkonten – „Neues Sachkonto …“ legt eins an."
                    : "Kein Sachkonto passt zu „" + ledgerSearch.getText().strip() + "“.");
        } else {
            chartSubtitle.setText(count);
            ledgerPlaceholder.setText("Noch keine Sachkonten – „Neues Sachkonto …“ legt eins an.");
        }
    }

    private ChartOfAccountsView selectedChart() {
        return chartTable.getSelectionModel().getSelectedItem();
    }

    private Window window() {
        return chartTable.getScene().getWindow();
    }
}
