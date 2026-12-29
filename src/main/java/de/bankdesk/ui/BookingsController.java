package de.bankdesk.ui;

import de.bankdesk.domain.Amounts;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.Ibans;
import de.bankdesk.service.AccountService;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.BankAccessService;
import de.bankdesk.service.RunningBalance;
import de.bankdesk.service.BookingCsvReader;
import de.bankdesk.service.BookingFilter;
import de.bankdesk.service.BookingFilter.Direction;
import de.bankdesk.service.BookingImportService;
import de.bankdesk.service.BookingQueryService;
import de.bankdesk.service.BookingRow;
import de.bankdesk.service.BookingTotals;
import de.bankdesk.service.LedgerAccountService;
import de.bankdesk.service.LedgerRuleForm;
import de.bankdesk.service.ValidationException;
import javafx.application.Platform;
import javafx.beans.binding.Bindings;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.ObjectProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.beans.property.StringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.collections.transformation.FilteredList;
import javafx.collections.transformation.SortedList;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.ComboBox;
import javafx.scene.control.DatePicker;
import javafx.scene.control.Label;
import javafx.scene.control.SplitPane;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.SelectionMode;
import javafx.scene.control.TableRow;
import org.kordamp.ikonli.javafx.FontIcon;
import javafx.scene.control.MenuItem;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.Tooltip;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.scene.input.TransferMode;
import javafx.stage.FileChooser;
import javafx.stage.Window;
import javafx.util.converter.DefaultStringConverter;
import javafx.util.converter.LocalDateStringConverter;
import org.springframework.stereotype.Component;

import java.io.File;
import java.math.BigDecimal;
import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.function.LongConsumer;
import java.util.ArrayList;
import java.util.List;

/**
 * Controller für {@code fxml/bookings.fxml} (Bereich "Umsätze"): links Zugänge und Konten, rechts die
 * Umsätze des gewählten Kontos mit Filter und Summenzeile. Der Filter ({@link BookingFilter}) wird
 * über eine {@link FilteredList} angewendet.
 */
@Component
public class BookingsController {

    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    /** Breite des Kontenbaums links in Pixeln, beim ersten Einblenden des Bereichs gesetzt. */
    static final double TREE_WIDTH = 415;
    /** Abzug für Rahmen und senkrechte Bildlaufleiste der Kontenliste bei der Breite der Füllspalte. */
    static final double FILL_COLUMN_MARGIN = 20;

    private final BankAccessService accessService;
    private final AccountService accountService;
    private final BookingQueryService bookingQueryService;
    private final LedgerAccountService ledgerAccountService;
    private final BankActions actions;
    private final DialogService dialogs;
    private final BookingImportService importService;
    private final StatusInfo statusInfo;

    private final ObservableList<BookingRow> bookings = FXCollections.observableArrayList();
    private final FilteredList<BookingRow> filtered = new FilteredList<>(bookings);
    private Runnable onDataChanged = () -> { };
    private LongConsumer onOpenOrders = id -> { };
    private LongConsumer onOpenStatements = id -> { };
    private AccountView current;
    /** Zeile, deren Sachkonto gerade eingegeben wird, und die Bezeichnung zur Eingabe (Vorschau). */
    private final ObjectProperty<BookingRow> editingRow = new SimpleObjectProperty<>();
    private final StringProperty editingName = new SimpleStringProperty();
    /** Kein Konto gewählt: Import nicht möglich. */
    private final BooleanProperty noAccount = new SimpleBooleanProperty(true);
    private boolean dividerPlaced;
    private final Runnable placeDivider = this::placeDivider;
    /** Hinweis an Vormerkungen; erst in {@code initialize} angelegt (braucht das JavaFX-Toolkit). */
    private Tooltip pendingTooltip;

    @FXML private SplitPane bookingsSplit;
    @FXML private Button roundCallButton;
    @FXML private Button fetchButton;
    @FXML private Button transferButton;
    @FXML private Button importButton;
    @FXML private Button datevButton;
    @FXML private TableView<AccountListEntry> accountList;
    @FXML private TableColumn<AccountListEntry, String> accountNameColumn;
    @FXML private TableColumn<AccountListEntry, BigDecimal> accountBalanceColumn;
    @FXML private TableColumn<AccountListEntry, Void> accountFillColumn;

    @FXML private Label accountTitle;
    @FXML private Label accountDetails;

    @FXML private DatePicker fromPicker;
    @FXML private DatePicker toPicker;
    @FXML private TextField minAmountField;
    @FXML private TextField maxAmountField;
    @FXML private TextField searchField;
    @FXML private ComboBox<Direction> directionBox;
    @FXML private Button resetFilterButton;

    @FXML private TableView<BookingRow> bookingTable;
    @FXML private TableColumn<BookingRow, LocalDate> dateColumn;
    @FXML private TableColumn<BookingRow, String> counterpartyColumn;
    @FXML private TableColumn<BookingRow, String> purposeColumn;
    @FXML private TableColumn<BookingRow, BigDecimal> amountColumn;
    @FXML private TableColumn<BookingRow, RunningBalance.Value> balanceColumn;
    @FXML private TableColumn<BookingRow, String> ledgerNumberColumn;
    @FXML private TableColumn<BookingRow, String> ledgerNameColumn;
    @FXML private Label totalsLabel;

    public BookingsController(BankAccessService accessService, AccountService accountService,
                              BookingQueryService bookingQueryService, LedgerAccountService ledgerAccountService,
                              BankActions actions, DialogService dialogs, BookingImportService importService,
                              StatusInfo statusInfo) {
        this.accessService = accessService;
        this.accountService = accountService;
        this.bookingQueryService = bookingQueryService;
        this.ledgerAccountService = ledgerAccountService;
        this.actions = actions;
        this.dialogs = dialogs;
        this.importService = importService;
        this.statusInfo = statusInfo;
    }

    /**
     * Kontextmenü eines gebuchten Umsatzes. Es gilt für die markierten Umsätze (Rechtsklick auf eine nicht markierte
     * Zeile markiert nur diese): „Regel aus Umsatz erstellen“ nur bei genau einem, „Sachkonten löschen“ für alle
     * markierten mit Sachkonto.
     */
    private ContextMenu bookingMenu(TableRow<BookingRow> row) {
        MenuItem createRule = new MenuItem("Regel aus Umsatz erstellen …", new FontIcon("fas-magic"));
        createRule.setOnAction(e -> createRuleFrom(row.getItem()));
        MenuItem clearLedger = new MenuItem("Sachkonten löschen", new FontIcon("fas-eraser"));
        clearLedger.setOnAction(e -> clearLedgerAccounts(selectedBookings()));
        ContextMenu menu = new ContextMenu(createRule, clearLedger);
        menu.setOnShowing(e -> {
            List<BookingRow> selected = selectedBookings();
            createRule.setDisable(selected.size() != 1);
            long withLedger = selected.stream().filter(b -> b.ledgerAccountNumber() != null).count();
            clearLedger.setText(withLedger > 1 ? "Sachkonten löschen (" + withLedger + " Umsätze)"
                    : "Sachkonto löschen");
            clearLedger.setDisable(withLedger == 0);
        });
        return menu;
    }

    /** Markierte, gespeicherte Umsätze (ohne Vormerkungen). */
    private List<BookingRow> selectedBookings() {
        return bookingTable.getSelectionModel().getSelectedItems().stream()
                .filter(b -> b != null && !b.pending()).toList();
    }

    /** „Sachkonten löschen“: entfernt nach Rückfrage die Sachkonten der Umsätze (nur die Zuordnung). */
    void clearLedgerAccounts(List<BookingRow> selected) {
        List<BookingRow> withLedger = selected.stream()
                .filter(b -> !b.pending() && b.ledgerAccountNumber() != null).toList();
        if (withLedger.isEmpty()) {
            return;
        }
        String what = withLedger.size() == 1 ? "1 Umsatz" : withLedger.size() + " Umsätzen";
        if (!dialogs.confirm(window(), "Sachkonten löschen", "Sachkonten entfernen?",
                "Die Zuordnung zum Sachkonto wird bei " + what + " entfernt. Die Umsätze selbst bleiben.")) {
            return;
        }
        int cleared = ledgerAccountService.clearLedgerAccounts(withLedger.stream().map(BookingRow::id).toList());
        withLedger.forEach(b -> replace(b, b.withoutLedgerAccount()));
        statusInfo.show("Sachkonten gelöscht", cleared == 1 ? "1 Umsatz hat kein Sachkonto mehr."
                : cleared + " Umsätze haben kein Sachkonto mehr.");
    }

    /** „Regel aus Umsatz erstellen“: Regel-Dialog mit Bankkonto und Suchwert des Umsatzes vorbelegt. */
    void createRuleFrom(BookingRow booking) {
        if (booking == null || booking.pending() || current == null) {
            return;
        }
        dialogs.newRule(window(), accountService.allAccounts(), LedgerRuleForm.fromBooking(booking, current.id()),
                        booking.displayPurpose())
                .ifPresent(saved -> {
                    if (saved.applied() == null) {
                        statusInfo.show("Regel angelegt", "Sie gilt für neue Umsätze; auf vorhandene wendet sie "
                                + "„Regel anwenden“ im Bereich „Regeln“ an.");
                    } else {
                        statusInfo.show("Regel angewendet", RulesController.appliedText(saved.applied()));
                        if (saved.applied() > 0 && current != null) {
                            load(current.id()); // Sachkonten und Verwendungszwecke neu anzeigen
                        }
                    }
                });
    }

    /** Kontextmenü der Kontenliste: „Daueraufträge anzeigen“ (Konto-ID). */
    void setOnOpenOrders(LongConsumer onOpenOrders) {
        this.onOpenOrders = onOpenOrders;
    }

    /** Kontextmenü der Kontenliste: „Kontoauszüge anzeigen“ (Konto-ID). */
    void setOnOpenStatements(LongConsumer onOpenStatements) {
        this.onOpenStatements = onOpenStatements;
    }

    /** Ein Abruf oder eine Überweisung hat Daten geändert (andere Ansichten neu laden). */
    void setOnDataChanged(Runnable onDataChanged) {
        this.onDataChanged = onDataChanged;
    }

    @FXML
    private void initialize() {
        // Die Trennlinie aus dem FXML ist nicht verlässlich: Der Bereich ist beim Start ausgeblendet, und die
        // SplitPane verschiebt sie schon beim Layout in falscher Größe. Daher nach dem ersten Layout-Durchlauf
        // mit eingeblendetem Bereich einmalig setzen (dann stimmt die Breite).
        bookingsSplit.sceneProperty().addListener((o, old, scene) -> {
            if (old != null) {
                old.removePostLayoutPulseListener(placeDivider);
            }
            if (scene != null && !dividerPlaced) {
                scene.addPostLayoutPulseListener(placeDivider);
            }
        });

        pendingTooltip = new Tooltip("Vorgemerkt: von der Bank noch nicht gebucht, wird nicht gespeichert.");
        // Kontenliste: Bank-Zugang als Gruppenkopf über beiden Spalten (AccountListRow), darunter seine Konten
        accountList.setRowFactory(t -> {
            AccountListRow row = new AccountListRow();
            // Wie im Bereich „Konten“; Gruppenköpfe (Bank-Zugang) ohne Menü
            ContextMenu menu = AccountContextMenu.create(
                    () -> row.getItem() == null ? null : row.getItem().account(), actions, this::window,
                    this::afterBankCall, id -> onOpenOrders.accept(id), id -> onOpenStatements.accept(id));
            row.contextMenuProperty().bind(Bindings.createObjectBinding(
                    () -> row.isEmpty() || row.getItem() == null || row.getItem().isAccess() ? null : menu,
                    row.emptyProperty(), row.itemProperty()));
            return row;
        });
        accountNameColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().label()));
        accountBalanceColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().balance()));
        accountBalanceColumn.setCellFactory(c -> new AmountCell<>(AccountListEntry::currency));
        // Füllspalte: nimmt den Platz rechts von „Saldo“; Rand für Rahmen und senkrechte Bildlaufleiste, sonst
        // erschiene eine waagerechte
        accountFillColumn.prefWidthProperty().bind(Bindings.max(0, accountList.widthProperty()
                .subtract(accountNameColumn.widthProperty()).subtract(accountBalanceColumn.widthProperty())
                .subtract(FILL_COLUMN_MARGIN)));
        accountList.getSelectionModel().selectedItemProperty().addListener((obs, old, item) -> {
            if (item != null && !item.isAccess() && (current == null || current.id() != item.account().id())) {
                load(item.account().id());
            }
        });

        dateColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().bookingDate()));
        dateColumn.setCellFactory(c -> dateCell());
        counterpartyColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().counterparty()));
        purposeColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().displayPurpose()));
        amountColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().amount()));
        amountColumn.setCellFactory(c -> new AmountCell<>(BookingRow::currency));
        // Saldo des Kontos nach der Buchung, unabhängig vom Filter (siehe RunningBalance)
        balanceColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().balance()));
        balanceColumn.setCellFactory(c -> new BalanceCell());
        balanceColumn.setSortable(false);
        ledgerNumberColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().ledgerAccountNumber()));
        ledgerNumberColumn.setCellFactory(c -> new TextFieldTableCell<>(new DefaultStringConverter()) {
            private boolean previewing;

            @Override
            public void startEdit() {
                // Vormerkungen sind nicht gespeichert: kein Sachkonto
                if (getTableRow() != null && getTableRow().getItem() != null && getTableRow().getItem().pending()) {
                    return;
                }
                super.startEdit();
                // Bezeichnung schon während der Eingabe in der Spalte „Kontobezeichnung“ zeigen
                if (isEditing() && getGraphic() instanceof TextField field) {
                    if (!previewing) {
                        field.textProperty().addListener((o, old, text) -> {
                            if (isEditing()) {
                                previewLedgerAccountName(getTableRow().getItem(), text);
                            }
                        });
                        previewing = true;
                    }
                    // Buchstaben statt Nummer: Vorschlagsliste aus dem Kontenplan des Bankkontos
                    LedgerAccountSuggest.attach(field, text -> ledgerAccountService.search(
                            current == null ? null : current.chartOfAccountsId(), text));
                    previewLedgerAccountName(getTableRow().getItem(), field.getText());
                }
            }

            @Override
            public void cancelEdit() {
                super.cancelEdit();
                editingRow.set(null);
            }

            @Override
            public void commitEdit(String value) {
                super.commitEdit(value);
                editingRow.set(null);
            }
        });
        ledgerNumberColumn.setOnEditCommit(e -> assignLedgerAccount(e.getRowValue(), e.getNewValue()));
        ledgerNameColumn.setCellValueFactory(c -> Bindings.createStringBinding(
                () -> c.getValue() == editingRow.get() ? editingName.get() : c.getValue().ledgerAccountName(),
                editingRow, editingName));

        // Doppelklick auf einen Umsatz zeigt die Details; in der Sachkonto-Spalte startet er die Eingabe.
        bookingTable.setRowFactory(t -> {
            TableRow<BookingRow> row = new TableRow<>() {
                private final ContextMenu menu = bookingMenu(this);

                @Override
                protected void updateItem(BookingRow item, boolean empty) {
                    super.updateItem(item, empty);
                    // Vormerkungen: kursiv und gedämpft, ohne Sachkonto (nicht gespeichert)
                    getStyleClass().remove("booking-pending");
                    if (!empty && item != null && item.pending()) {
                        getStyleClass().add("booking-pending");
                    }
                    setTooltip(!empty && item != null && item.pending() ? pendingTooltip : null);
                    // Vormerkungen sind nicht gespeichert: keine Regel daraus
                    setContextMenu(!empty && item != null && !item.pending() ? menu : null);
                }
            };
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()
                        && !inColumn(e.getPickResult().getIntersectedNode(), ledgerNumberColumn)) {
                    BookingRow shown = row.getItem();
                    dialogs.showBooking(window(), current, shown).ifPresent(updated -> replace(shown, updated));
                }
            });
            return row;
        });

        // Mehrere Umsätze markierbar (Strg/Umschalt), z. B. für „Sachkonten löschen“ im Kontextmenü.
        bookingTable.getSelectionModel().setSelectionMode(SelectionMode.MULTIPLE);

        // Nur die Sachkonto-Spalte ist editierbar.
        bookingTable.setEditable(true);
        bookingTable.getColumns().forEach(column -> column.setEditable(column == ledgerNumberColumn));

        SortedList<BookingRow> sorted = new SortedList<>(filtered);
        sorted.comparatorProperty().bind(bookingTable.comparatorProperty());
        bookingTable.setItems(sorted);

        directionBox.getItems().setAll(Direction.values());
        directionBox.getSelectionModel().select(Direction.ALL);

        LocalDateStringConverter converter = new LocalDateStringConverter(DATE, DATE);
        fromPicker.setConverter(converter);
        toPicker.setConverter(converter);

        fromPicker.valueProperty().addListener((o, a, b) -> applyFilter());
        toPicker.valueProperty().addListener((o, a, b) -> applyFilter());
        minAmountField.textProperty().addListener((o, a, b) -> applyFilter());
        maxAmountField.textProperty().addListener((o, a, b) -> applyFilter());
        searchField.textProperty().addListener((o, a, b) -> applyFilter());
        directionBox.valueProperty().addListener((o, a, b) -> applyFilter());

        roundCallButton.disableProperty().bind(actions.runningProperty());
        fetchButton.disableProperty().bind(actions.runningProperty());
        transferButton.disableProperty().bind(actions.runningProperty());
        // Während eines Bankabrufs kein Import: beide schreiben Umsätze desselben Kontos
        importButton.disableProperty().bind(actions.runningProperty().or(noAccount));
        datevButton.disableProperty().bind(actions.runningProperty().or(noAccount));
        setUpDragAndDrop();

        showEmpty();
    }

    // ---- Öffentliche Steuerung (MainController) -------------------------------------------

    /** Zeigt die Umsätze eines Kontos und wählt es in der Kontenliste aus. */
    void showAccount(long accountId) {
        reloadTree();
        load(accountId);
        selectInList(accountId);
    }

    /** Lädt Zugänge und Konten der Kontenliste neu und behält das gewählte Konto bei. */
    void reloadTree() {
        List<AccountListEntry> entries = new ArrayList<>();
        for (BankAccess access : accessService.findAll()) {
            entries.add(AccountListEntry.of(access));
            for (AccountView account : accountService.accounts(access.getId())) {
                if (account.isDepot()) {
                    continue; // Depots haben keine Geldumsätze, sie stehen im Bereich "Depot"
                }
                entries.add(AccountListEntry.of(access, account));
            }
        }
        accountList.getItems().setAll(entries);
        if (current != null) {
            if (accountService.account(current.id()).isPresent()) {
                load(current.id());
                selectInList(current.id());
            } else {
                showEmpty();
            }
        }
    }

    // ---- Aktionen -------------------------------------------------------------------------

    @FXML
    private void onRoundCall() {
        actions.synchronizeAll(window(), this::afterBankCall);
    }

    @FXML
    private void onImport() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Umsätze importieren");
        chooser.getExtensionFilters().add(new FileChooser.ExtensionFilter("CSV-Dateien (*.csv)", "*.csv", "*.CSV"));
        File file = chooser.showOpenDialog(window());
        if (file != null) {
            importFile(file.toPath());
        }
    }

    /** Liest die CSV-Datei und öffnet den Import-Dialog für das gewählte Konto (Button und Drag & Drop). */
    void importFile(Path file) {
        if (current == null) {
            statusInfo.warn("Kein Konto gewählt", "Bitte links das Konto wählen, in das importiert werden soll.");
            return;
        }
        if (actions.runningProperty().get()) {
            statusInfo.warn("Import nicht möglich", "Bitte warten, bis der Bankabruf beendet ist.");
            return;
        }
        BookingCsvReader.CsvTable table;
        try {
            table = importService.read(file);
        } catch (ValidationException e) {
            statusInfo.warn("Import nicht möglich", String.join("\n", e.errors()));
            return;
        }
        AccountView account = current;
        dialogs.importBookings(window(), account, table).ifPresent(result -> {
            load(account.id());
            onDataChanged.run();
            statusInfo.show("Import abgeschlossen", (result.created() == 1 ? "1 Umsatz" : result.created() + " Umsätze")
                    + " neu, " + result.skipped() + " übersprungen.");
        });
    }

    /**
     * DATEV-Export der Umsätze des gewählten Kontos. Der Filter der Tabelle gilt mit: exportiert wird nur, was sie
     * zeigt (Vormerkungen nie), eingeschränkt auf den Zeitraum im Dialog.
     */
    @FXML
    private void onDatevExport() {
        if (current == null) {
            return;
        }
        dialogs.datevExport(window(), current, currentFilter()).ifPresent(result -> {
            onDataChanged.run(); // Sachkonto des Bankkontos kann sich geändert haben (Bereich „Konten“)
            statusInfo.show("DATEV-Export abgeschlossen", (result.count() == 1 ? "1 Umsatz" : result.count()
                    + " Umsätze") + " → " + result.file());
        });
    }

    /** Eine CSV-Datei, die auf die Umsatztabelle gezogen wird, startet den Import ins gewählte Konto. */
    private void setUpDragAndDrop() {
        bookingTable.setOnDragOver(e -> {
            if (!importButton.isDisabled() && ChartsOfAccountsController.csvFile(e.getDragboard()) != null) {
                e.acceptTransferModes(TransferMode.COPY);
                if (!bookingTable.getStyleClass().contains("drop-target")) {
                    bookingTable.getStyleClass().add("drop-target");
                }
            }
            e.consume();
        });
        bookingTable.setOnDragExited(e -> bookingTable.getStyleClass().remove("drop-target"));
        bookingTable.setOnDragDropped(e -> {
            File file = ChartsOfAccountsController.csvFile(e.getDragboard());
            e.setDropCompleted(file != null);
            e.consume();
            bookingTable.getStyleClass().remove("drop-target");
            if (file != null) {
                // Erst nach dem Ende von Drag & Drop den (modalen) Dialog öffnen
                Platform.runLater(() -> importFile(file.toPath()));
            }
        });
    }

    @FXML
    private void onFetch() {
        Long accessId = current != null ? Long.valueOf(current.accessId()) : selectedAccessId();
        if (accessId != null) {
            actions.synchronize(window(), accessId, true, this::afterBankCall);
        }
    }

    @FXML
    private void onTransfer() {
        actions.transfer(window(), current == null ? null : current.id(), this::afterBankCall);
    }

    @FXML
    private void onResetFilter() {
        fromPicker.setValue(null);
        toPicker.setValue(null);
        minAmountField.clear();
        maxAmountField.clear();
        searchField.clear();
        directionBox.getSelectionModel().select(Direction.ALL);
        applyFilter();
    }

    /**
     * Bezeichnung zur gerade eingegebenen Sachkontonummer aus dem Kontenplan des Bankkontos (ohne Plan keine,
     * wie nach dem Speichern).
     */
    private void previewLedgerAccountName(BookingRow row, String input) {
        Long chartId = current == null ? null : current.chartOfAccountsId();
        editingName.set(chartId == null ? null : ledgerAccountService.ledgerAccountName(chartId, input).orElse(null));
        editingRow.set(row);
    }

    /** Speichert das eingegebene Sachkonto und ersetzt die Zeile; ungültige Eingaben werden gemeldet. */
    private void assignLedgerAccount(BookingRow row, String input) {
        try {
            replace(row, ledgerAccountService.assign(row.id(), input).withBalance(row.balance()));
        } catch (ValidationException e) {
            bookingTable.refresh();
            Alert alert = new Alert(Alert.AlertType.ERROR, e.getMessage(), ButtonType.OK);
            alert.initOwner(window());
            alert.setTitle("BankDesk");
            alert.setHeaderText("Ungültige Kontonummer");
            alert.show();
        }
    }

    /** Ersetzt eine Zeile nach dem Speichern (Saldo bleibt, er hängt nicht an Zweck oder Sachkonto). */
    private void replace(BookingRow row, BookingRow updated) {
        int index = bookings.indexOf(row);
        if (index >= 0) {
            bookings.set(index, updated);
        }
    }

    private void afterBankCall() {
        reloadTree();
        onDataChanged.run();
    }

    // ---- Hilfsmethoden --------------------------------------------------------------------

    private void load(long accountId) {
        AccountView account = accountService.account(accountId).orElse(null);
        if (account == null) {
            showEmpty();
            return;
        }
        current = account;
        noAccount.set(false);
        accountTitle.setText(account.displayName());
        StringBuilder details = new StringBuilder();
        if (!account.formattedIdentifier().isEmpty()) {
            details.append(account.formattedIdentifier()).append(" · ");
        }
        details.append(account.accessName());
        if (account.balance() != null) {
            details.append(" · Saldo ").append(Amounts.format(account.balance(), account.currency()));
            if (account.balanceTimestamp() != null) {
                details.append(" (Stand ").append(AccountsController.TIMESTAMP.format(account.balanceTimestamp()))
                        .append(')');
            }
        }
        if (account.bookingsFetchedAt() == null) {
            details.append(" · Umsätze noch nicht abgerufen");
        }
        accountDetails.setText(details.toString());
        bookings.setAll(bookingQueryService.bookings(accountId));
        applyFilter();
    }

    private void showEmpty() {
        current = null;
        noAccount.set(true);
        accountTitle.setText("Kein Konto gewählt");
        accountDetails.setText("Links ein Konto auswählen. Konten kommen über „Salden aktualisieren“ unter „Konten“.");
        bookings.clear();
        applyFilter();
    }

    private void selectInList(long accountId) {
        accountList.getItems().stream().filter(e -> !e.isAccess() && e.account().id() == accountId).findFirst()
                .ifPresent(e -> {
                    accountList.getSelectionModel().select(e);
                    accountList.scrollTo(e);
                });
    }

    private Long selectedAccessId() {
        AccountListEntry item = accountList.getSelectionModel().getSelectedItem();
        return item == null ? null : item.accessId();
    }

    private void applyFilter() {
        BookingFilter filter = currentFilter();
        filtered.setPredicate(filter);
        updateTotals();
    }

    /** Filter aus den Eingabefeldern. Ungültige Beträge werden markiert und ignoriert. */
    BookingFilter currentFilter() {
        return BookingFilter.NONE
                .withFrom(fromPicker.getValue())
                .withTo(toPicker.getValue())
                .withMinAmount(amountOrNull(minAmountField))
                .withMaxAmount(amountOrNull(maxAmountField))
                .withText(searchField.getText())
                .withDirection(directionBox.getValue());
    }

    private static BigDecimal amountOrNull(TextField field) {
        String text = field.getText();
        field.getStyleClass().remove("invalid");
        if (text == null || text.isBlank()) {
            return null;
        }
        try {
            return Amounts.parse(text).abs();
        } catch (IllegalArgumentException e) {
            field.getStyleClass().add("invalid");
            return null;
        }
    }

    private void updateTotals() {
        List<BookingRow> rows = List.copyOf(filtered);
        BookingTotals totals = BookingTotals.of(rows, current == null ? null : current.currency());
        String count = totals.count() == 1 ? "1 Umsatz" : totals.count() + " Umsätze";
        long booked = bookings.stream().filter(row -> !row.pending()).count();
        if (current != null && totals.count() != booked) {
            count += " (von " + booked + ")";
        }
        String text = count
                + "   ·   Eingänge " + totals.format(totals.incoming())
                + "   ·   Ausgänge " + totals.format(totals.outgoing())
                + "   ·   Summe " + totals.format(totals.sum());
        if (totals.pendingCount() > 0) {
            text += "   ·   vorgemerkt: " + totals.pendingCount() + " ("
                    + totals.format(totals.pendingSum()) + ")";
        }
        totalsLabel.setText(text);
    }

    private static TableCell<BookingRow, LocalDate> dateCell() {
        return new TableCell<>() {
            @Override
            protected void updateItem(LocalDate date, boolean empty) {
                super.updateItem(date, empty);
                setText(empty || date == null ? null : DATE.format(date));
            }
        };
    }

    /**
     * Setzt die Trennlinie einmalig nach einem Layout-Durchlauf, in dem der Bereich eingeblendet war; danach
     * verschiebt sie sich anteilig mit der Fensterbreite.
     */
    private void placeDivider() {
        double width = bookingsSplit.getWidth();
        if (dividerPlaced || !bookingsSplit.getParent().isManaged() || width <= TREE_WIDTH) {
            return;
        }
        dividerPlaced = true;
        bookingsSplit.getScene().removePostLayoutPulseListener(placeDivider);
        // vom Benutzer gezogen und gespeichert (Feature 43): setzt UiStateBinder
        if (!UiStateBinder.hasSavedDivider(bookingsSplit)) {
            bookingsSplit.setDividerPositions(TREE_WIDTH / width);
        }
    }

    /** Liegt der Knoten in einer Zelle der Spalte? */
    private static boolean inColumn(Node node, TableColumn<?, ?> column) {
        for (Node n = node; n != null; n = n.getParent()) {
            if (n instanceof TableCell<?, ?> cell) {
                return cell.getTableColumn() == column;
            }
        }
        return false;
    }

    private Window window() {
        return bookingTable.getScene().getWindow();
    }
}
