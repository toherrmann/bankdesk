package de.bankdesk.ui;

import de.bankdesk.domain.Amounts;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.BookingFilter;
import de.bankdesk.service.LedgerAccountService;
import de.bankdesk.service.ValidationException;
import de.bankdesk.service.datev.DatevExportDefaults;
import de.bankdesk.service.datev.DatevExportForm;
import de.bankdesk.service.datev.DatevExportPreview;
import de.bankdesk.service.datev.DatevExportResult;
import de.bankdesk.service.datev.DatevExportService;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.TextField;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/**
 * Controller für {@code fxml/datev-export-dialog.fxml}: fragt Beraternummer, Mandantennummer, Sachkonto des
 * Bankkontos, Zeitraum und Exportdatei ab, zeigt bei jeder Änderung, was exportiert würde, und sperrt „Exportieren“,
 * solange {@link DatevExportService#prepare} Fehler meldet (z. B. Umsätze ohne Sachkonto). Ein aktiver Umsatzfilter
 * gilt zusätzlich zum Zeitraum.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class DatevExportDialogController {

    private static final String LEDGER_LABEL = "Sachkonto des Bankkontos";

    private final DatevExportService service;
    private final LedgerAccountService ledgerAccounts;
    private final DialogService dialogs;

    @FXML private Label accountLabel;
    @FXML private TextField consultantField;
    @FXML private TextField clientField;
    @FXML private TextField ledgerField;
    @FXML private Label ledgerLabel;
    @FXML private DatePicker fromPicker;
    @FXML private DatePicker toPicker;
    @FXML private TextField fileField;
    @FXML private Label filterLabel;
    @FXML private Label summaryLabel;
    @FXML private Label errorLabel;
    @FXML private Button exportButton;

    private AccountView account;
    private BookingFilter filter = BookingFilter.NONE;
    private Long chartId;
    private DatevExportResult result;

    public DatevExportDialogController(DatevExportService service, LedgerAccountService ledgerAccounts,
                                       DialogService dialogs) {
        this.service = service;
        this.ledgerAccounts = ledgerAccounts;
        this.dialogs = dialogs;
    }

    @FXML
    private void initialize() {
        consultantField.textProperty().addListener((o, a, b) -> refresh());
        clientField.textProperty().addListener((o, a, b) -> refresh());
        ledgerField.textProperty().addListener((o, a, b) -> refresh());
        // Buchstaben statt Nummer: Vorschlagsliste aus dem Kontenplan des Bankkontos
        LedgerAccountSuggest.attach(ledgerField, text -> ledgerAccounts.search(chartId, text));
        fromPicker.valueProperty().addListener((o, a, b) -> refresh());
        toPicker.valueProperty().addListener((o, a, b) -> refresh());
        fileField.textProperty().addListener((o, a, b) -> refresh());
    }

    /**
     * @param filter Umsatzfilter des Bereichs „Umsätze“; sein Zeitraum belegt den Zeitraum vor, die übrigen Kriterien
     *               gelten beim Export zusätzlich
     */
    void init(AccountView account, BookingFilter filter) {
        this.account = account;
        this.filter = filter == null ? BookingFilter.NONE : filter;
        DatevExportDefaults defaults = service.defaults(account.id(), this.filter);
        chartId = defaults.chartId();
        accountLabel.setText(account.toString());
        consultantField.setText(defaults.consultantNumber());
        clientField.setText(defaults.clientNumber());
        ledgerField.setText(defaults.bankLedgerAccount());
        fromPicker.setValue(defaults.from());
        toPicker.setValue(defaults.to());
        fileField.setText(defaults.file().toString());
        String criteria = describe(this.filter);
        filterLabel.setText(criteria.isEmpty() ? "" : "Es gilt der Umsatzfilter: " + criteria + ".");
        show(filterLabel, !criteria.isEmpty());
        refresh();
    }

    /** Ergebnis; leer = abgebrochen. */
    Optional<DatevExportResult> getResult() {
        return Optional.ofNullable(result);
    }

    /** Kriterien des Filters außer dem Zeitraum (der steht im Dialog), z. B. {@code Text „Miete“, nur Ausgänge}. */
    static String describe(BookingFilter filter) {
        List<String> parts = new ArrayList<>();
        if (filter.text() != null) {
            parts.add("Text „" + filter.text() + "“");
        }
        if (filter.minAmount() != null && filter.maxAmount() != null) {
            parts.add("Betrag " + Amounts.format(filter.minAmount(), null) + " bis "
                    + Amounts.format(filter.maxAmount(), null));
        } else if (filter.minAmount() != null) {
            parts.add("Betrag ab " + Amounts.format(filter.minAmount(), null));
        } else if (filter.maxAmount() != null) {
            parts.add("Betrag bis " + Amounts.format(filter.maxAmount(), null));
        }
        switch (filter.direction()) {
            case INCOMING -> parts.add("nur Eingänge");
            case OUTGOING -> parts.add("nur Ausgänge");
            case ALL -> { }
        }
        return String.join(", ", parts);
    }

    private void refresh() {
        if (account == null) {
            return; // init läuft noch
        }
        ledgerLabel.setText(LEDGER_LABEL + ledgerAccounts.ledgerAccountName(chartId, ledgerField.getText())
                .map(name -> ": " + name).orElse(""));
        DatevExportPreview preview = service.prepare(form());
        String currency = account.currency();
        summaryLabel.setText((preview.count() == 1 ? "1 Umsatz" : preview.count() + " Umsätze")
                + " · Eingänge " + Amounts.format(preview.incoming(), currency)
                + " · Ausgänge " + Amounts.format(preview.outgoing(), currency));
        showErrors(preview.errors());
        exportButton.setDisable(!preview.exportable());
    }

    private DatevExportForm form() {
        return new DatevExportForm(account.id(), fromPicker.getValue(), toPicker.getValue(), filter,
                consultantField.getText(), clientField.getText(), ledgerField.getText(), file());
    }

    private Path file() {
        String text = fileField.getText();
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return Path.of(text.strip());
        } catch (InvalidPathException e) {
            return null;
        }
    }

    @FXML
    private void onBrowse() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("DATEV-Exportdatei");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV-Dateien (*.csv)", "*.csv", "*.CSV"));
        Path current = file();
        if (current != null) {
            Path parent = current.toAbsolutePath().getParent();
            if (parent != null && Files.isDirectory(parent)) {
                chooser.setInitialDirectory(parent.toFile());
            }
            chooser.setInitialFileName(current.getFileName().toString());
        } else {
            chooser.setInitialFileName(DatevExportService.FILE_NAME);
        }
        File chosen = chooser.showSaveDialog(window());
        if (chosen != null) {
            fileField.setText(chosen.getAbsolutePath());
        }
    }

    @FXML
    private void onExport() {
        DatevExportForm form = form();
        if (form.file() != null && Files.exists(form.file()) && !dialogs.confirm(window(), "DATEV-Export",
                "Datei überschreiben?", "Die Datei " + form.file().toAbsolutePath() + " gibt es schon. Ersetzen?")) {
            return;
        }
        try {
            result = service.export(form);
        } catch (ValidationException e) {
            showErrors(e.errors());
            return;
        } catch (UncheckedIOException e) {
            showErrors(List.of(e.getMessage()));
            return;
        }
        close();
    }

    @FXML
    private void onCancel() {
        close();
    }

    private void showErrors(List<String> errors) {
        errorLabel.setText(String.join("\n", errors));
        show(errorLabel, !errors.isEmpty()); // die Höhe folgt dem Inhalt (DialogSizing)
    }

    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    private javafx.stage.Window window() {
        return exportButton.getScene().getWindow();
    }

    private void close() {
        ((Stage) exportButton.getScene().getWindow()).close();
    }
}
