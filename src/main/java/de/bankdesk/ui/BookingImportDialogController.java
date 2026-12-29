package de.bankdesk.ui;

import de.bankdesk.service.AccountView;
import de.bankdesk.service.BookingCsvField;
import de.bankdesk.service.BookingCsvFormat;
import de.bankdesk.service.BookingCsvFormat.DateStyle;
import de.bankdesk.service.BookingCsvReader;
import de.bankdesk.service.BookingCsvReader.CsvTable;
import de.bankdesk.service.BookingCsvReader.ParseResult;
import de.bankdesk.service.BookingImportService;
import de.bankdesk.service.BookingImportService.BookingImportResult;
import de.bankdesk.service.BookingImportService.ImportPreview;
import de.bankdesk.service.BookingImportService.ImportStatus;
import de.bankdesk.service.ImportedBooking;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.ListView;
import javafx.scene.control.Spinner;
import javafx.scene.control.SpinnerValueFactory;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.layout.GridPane;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/**
 * Controller für {@code fxml/booking-import-dialog.fxml}: zeigt die erkannten Einstellungen und die
 * Spaltenzuordnung einer CSV-Datei, liest bei jeder Änderung neu ein und zeigt Vorschau mit Status
 * (neu / Tag schon vorhanden / heute oder später) oder die Fehler. „Importieren“ speichert die neuen
 * Umsätze über {@link BookingImportService}.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class BookingImportDialogController {

    /** Eine Zeile der Vorschau. */
    record PreviewRow(ImportedBooking booking, ImportStatus status) {
    }

    /** Auswahl einer Spalte der Datei oder „– keine –“ ({@code index} {@code null}). */
    record ColumnChoice(Integer index, String header) {
        static final ColumnChoice NONE = new ColumnChoice(null, null);

        @Override
        public String toString() {
            return index == null ? "– keine –" : (index + 1) + ": " + (header.isBlank() ? "(ohne Namen)" : header);
        }
    }

    /** Trennzeichen zur Auswahl. */
    record DelimiterChoice(char value, String label) {
        static final List<DelimiterChoice> ALL = List.of(new DelimiterChoice(';', "Semikolon ;"),
                new DelimiterChoice(',', "Komma ,"), new DelimiterChoice('\t', "Tabulator"));

        static DelimiterChoice of(char value) {
            return ALL.stream().filter(c -> c.value() == value).findFirst().orElse(ALL.getFirst());
        }

        @Override
        public String toString() {
            return label;
        }
    }

    private final BookingImportService service;

    @FXML private Label accountLabel;
    @FXML private Label fileLabel;
    @FXML private ComboBox<DelimiterChoice> delimiterBox;
    @FXML private Spinner<Integer> headerLineSpinner;
    @FXML private ComboBox<DateStyle> dateStyleBox;
    @FXML private ComboBox<String> decimalBox;
    @FXML private GridPane mappingGrid;
    @FXML private Label summaryLabel;
    @FXML private VBox errorBox;
    @FXML private ListView<String> errorList;
    @FXML private TableView<PreviewRow> bookingPreviewTable;
    @FXML private TableColumn<PreviewRow, Number> lineColumn;
    @FXML private TableColumn<PreviewRow, String> dateColumn;
    @FXML private TableColumn<PreviewRow, BigDecimal> amountColumn;
    @FXML private TableColumn<PreviewRow, String> counterpartyColumn;
    @FXML private TableColumn<PreviewRow, String> purposeColumn;
    @FXML private TableColumn<PreviewRow, String> statusColumn;
    @FXML private Button importButton;

    private final Map<BookingCsvField, ComboBox<ColumnChoice>> columnBoxes = new EnumMap<>(BookingCsvField.class);
    private AccountView account;
    private CsvTable table;
    private BookingCsvFormat format;
    private ParseResult parsed;
    private ImportPreview preview;
    private BookingImportResult result;
    /** Während Auswahlfelder aus dem Format befüllt werden, lösen sie kein neues Einlesen aus. */
    private boolean updating;

    public BookingImportDialogController(BookingImportService service) {
        this.service = service;
    }

    @FXML
    private void initialize() {
        lineColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().booking().line()));
        dateColumn.setCellValueFactory(c -> new SimpleStringProperty(
                BookingsController.DATE.format(c.getValue().booking().bookingDate())));
        amountColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().booking().amount()));
        amountColumn.setCellFactory(c -> new AmountCell<>(row -> row.booking().currency()));
        counterpartyColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().booking().counterparty()));
        purposeColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().booking().purpose()));
        statusColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().status().label()));

        delimiterBox.getItems().setAll(DelimiterChoice.ALL);
        dateStyleBox.getItems().setAll(DateStyle.values());
        decimalBox.getItems().setAll("Komma ,", "Punkt .");
        headerLineSpinner.setValueFactory(new SpinnerValueFactory.IntegerSpinnerValueFactory(1, 9999, 1));

        // Trennzeichen und Kopfzeile ändern die Spalten: Zuordnung neu vorbelegen
        delimiterBox.valueProperty().addListener((o, old, choice) -> {
            if (!updating && choice != null) {
                changeFormat(BookingCsvReader.withDetectedColumns(table, format.withDelimiter(choice.value())));
            }
        });
        headerLineSpinner.valueProperty().addListener((o, old, line) -> {
            if (!updating && line != null) {
                changeFormat(BookingCsvReader.withDetectedColumns(table, format.withHeaderLine(line)));
            }
        });
        dateStyleBox.valueProperty().addListener((o, old, style) -> {
            if (!updating && style != null) {
                changeFormat(format.withDateStyle(style));
            }
        });
        decimalBox.valueProperty().addListener((o, old, value) -> {
            if (!updating && value != null) {
                changeFormat(format.withDecimalSeparator(value.startsWith("Punkt") ? '.' : ','));
            }
        });

        int index = 0;
        for (BookingCsvField field : BookingCsvField.values()) {
            ComboBox<ColumnChoice> box = new ComboBox<>();
            box.setId("column-" + field.name());
            box.setMaxWidth(Double.MAX_VALUE);
            box.valueProperty().addListener((o, old, choice) -> {
                if (!updating) {
                    changeFormat(format.withColumn(field, choice == null ? null : choice.index()));
                }
            });
            columnBoxes.put(field, box);
            Label label = new Label(field.label() + (field.required() ? " *" : ""));
            label.setMinWidth(Label.USE_PREF_SIZE);
            mappingGrid.add(label, (index % 2) * 2, index / 2);
            mappingGrid.add(box, (index % 2) * 2 + 1, index / 2);
            index++;
        }
    }

    /** Datei und Zielkonto; die Einstellungen werden aus der Datei erkannt. */
    void init(AccountView account, CsvTable table) {
        this.account = account;
        this.table = table;
        accountLabel.setText(account.toString());
        fileLabel.setText(table.fileName());
        changeFormat(BookingCsvReader.detect(table));
    }

    /** Ergebnis des Imports; leer = abgebrochen. */
    Optional<BookingImportResult> getResult() {
        return Optional.ofNullable(result);
    }

    @FXML
    private void onImport() {
        if (parsed == null || !parsed.valid()) {
            return;
        }
        result = service.importBookings(account.id(), parsed.bookings());
        close();
    }

    @FXML
    private void onCancel() {
        close();
    }

    // ---- Hilfsmethoden --------------------------------------------------------------------

    /** Übernimmt das Format in die Auswahlfelder und liest die Datei neu ein. */
    private void changeFormat(BookingCsvFormat changed) {
        format = changed;
        updating = true;
        try {
            delimiterBox.setValue(DelimiterChoice.of(format.delimiter()));
            headerLineSpinner.getValueFactory().setValue(format.headerLine());
            dateStyleBox.setValue(format.dateStyle());
            decimalBox.setValue(format.decimalSeparator() == '.' ? "Punkt ." : "Komma ,");
            List<ColumnChoice> choices = new ArrayList<>();
            choices.add(ColumnChoice.NONE);
            List<String> headers = BookingCsvReader.headers(table, format);
            for (int i = 0; i < headers.size(); i++) {
                choices.add(new ColumnChoice(i, headers.get(i)));
            }
            columnBoxes.forEach((field, box) -> {
                box.getItems().setAll(choices);
                Integer column = format.columns().get(field);
                box.setValue(column == null || column >= headers.size() ? ColumnChoice.NONE : choices.get(column + 1));
            });
        } finally {
            updating = false;
        }
        refresh();
    }

    /** Liest die Datei mit dem aktuellen Format und zeigt Vorschau oder Fehler. */
    private void refresh() {
        parsed = BookingCsvReader.parse(table, format, account.iban(), account.currency());
        if (!parsed.valid()) {
            preview = null;
            bookingPreviewTable.getItems().clear();
            errorList.getItems().setAll(parsed.errors());
            // Die leere Vorschau weicht der Fehlerliste, sonst wird der Dialog zu hoch
            show(errorBox, true);
            show(bookingPreviewTable, false);
            summaryLabel.setText(parsed.errors().size() == 1 ? "1 Fehler" : parsed.errors().size() + " Fehler");
            importButton.setDisable(true);
            return;
        }
        show(errorBox, false);
        show(bookingPreviewTable, true);
        preview = service.preview(account.id(), parsed.bookings());
        List<PreviewRow> rows = new ArrayList<>();
        for (int i = 0; i < parsed.bookings().size(); i++) {
            rows.add(new PreviewRow(parsed.bookings().get(i), preview.statuses().get(i)));
        }
        bookingPreviewTable.getItems().setAll(rows);
        int total = parsed.bookings().size();
        summaryLabel.setText((total == 1 ? "1 Umsatz" : total + " Umsätze") + ": " + preview.newCount() + " neu, "
                + preview.skippedCount() + " übersprungen (Tag schon vorhanden oder heute/später)");
        importButton.setDisable(preview.newCount() == 0);
    }

    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private void close() {
        ((Stage) importButton.getScene().getWindow()).close();
    }
}
