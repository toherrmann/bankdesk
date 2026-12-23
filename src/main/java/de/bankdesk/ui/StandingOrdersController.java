package de.bankdesk.ui;

import de.bankdesk.bank.BankJobs;
import de.bankdesk.domain.Ibans;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.OrdersView;
import de.bankdesk.service.ScheduledTransferRow;
import de.bankdesk.service.StandingOrderRow;
import de.bankdesk.service.StandingOrderService;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.input.MouseButton;
import javafx.stage.Window;
import javafx.util.StringConverter;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Objects;

/**
 * Controller für {@code fxml/standingorders.fxml} (Bereich "Daueraufträge"): Daueraufträge und vorgemerkte
 * Terminüberweisungen eines Kontos, wie zuletzt abgerufen. Abrufen, Anlegen, Ändern und Löschen laufen über
 * {@link BankActions}; Aktionen, die die Bank laut UPD nicht erlaubt, sind gesperrt. Enthält keine Fachlogik.
 */
@Component
public class StandingOrdersController {

    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private final StandingOrderService service;
    private final BankActions actions;
    private final StatusInfo statusInfo;

    private final ObservableList<AccountView> accountList = FXCollections.observableArrayList();
    private final ObservableList<StandingOrderRow> standingOrders = FXCollections.observableArrayList();
    private final ObservableList<ScheduledTransferRow> scheduledTransfers = FXCollections.observableArrayList();
    /** Unterdrückt das Neuladen, während die Kontoliste neu befüllt wird. */
    private boolean updating;

    @FXML private ComboBox<AccountView> accountBox;
    @FXML private Label title;
    @FXML private Label subtitle;
    @FXML private Label countLabel;
    @FXML private Button fetchButton;
    @FXML private Button fetchAllButton;
    @FXML private Button newButton;
    @FXML private Button editButton;
    @FXML private Button deleteButton;

    @FXML private TableView<StandingOrderRow> standingTable;
    @FXML private Label standingPlaceholder;
    @FXML private TableColumn<StandingOrderRow, String> recipientColumn;
    @FXML private TableColumn<StandingOrderRow, String> ibanColumn;
    @FXML private TableColumn<StandingOrderRow, BigDecimal> amountColumn;
    @FXML private TableColumn<StandingOrderRow, String> scheduleColumn;
    @FXML private TableColumn<StandingOrderRow, String> nextColumn;
    @FXML private TableColumn<StandingOrderRow, String> lastColumn;
    @FXML private TableColumn<StandingOrderRow, String> purposeColumn;

    @FXML private TableView<ScheduledTransferRow> scheduledTable;
    @FXML private Label scheduledPlaceholder;
    @FXML private TableColumn<ScheduledTransferRow, String> dateColumn;
    @FXML private TableColumn<ScheduledTransferRow, String> scheduledRecipientColumn;
    @FXML private TableColumn<ScheduledTransferRow, String> scheduledIbanColumn;
    @FXML private TableColumn<ScheduledTransferRow, BigDecimal> scheduledAmountColumn;
    @FXML private TableColumn<ScheduledTransferRow, String> scheduledPurposeColumn;

    public StandingOrdersController(StandingOrderService service, BankActions actions, StatusInfo statusInfo) {
        this.service = service;
        this.actions = actions;
        this.statusInfo = statusInfo;
    }

    @FXML
    private void initialize() {
        accountBox.setItems(accountList);
        accountBox.setConverter(new StringConverter<>() {
            @Override
            public String toString(AccountView account) {
                return account == null ? "" : account.accessName() + " – " + account.displayName() + " · "
                        + account.formattedIdentifier();
            }

            @Override
            public AccountView fromString(String text) {
                return null;
            }
        });
        accountBox.valueProperty().addListener((o, old, account) -> {
            if (!updating) {
                load();
            }
        });

        recipientColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().recipientName()));
        ibanColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().recipientIban()));
        ibanColumn.setCellFactory(c -> new IbanCell<>(this::copied));
        amountColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().amount()));
        amountColumn.setCellFactory(c -> new AmountCell<>(StandingOrderRow::currency));
        scheduleColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().schedule().describe()));
        nextColumn.setCellValueFactory(c -> new SimpleStringProperty(date(c.getValue().nextDate())));
        lastColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().lastDate() == null ? "unbefristet"
                : date(c.getValue().lastDate())));
        purposeColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().purpose()));
        standingTable.setItems(standingOrders);

        dateColumn.setCellValueFactory(c -> new SimpleStringProperty(date(c.getValue().executionDate())));
        scheduledRecipientColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().recipientName()));
        scheduledIbanColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().recipientIban()));
        scheduledIbanColumn.setCellFactory(c -> new IbanCell<>(this::copied));
        scheduledAmountColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().amount()));
        scheduledAmountColumn.setCellFactory(c -> new AmountCell<>(ScheduledTransferRow::currency));
        scheduledPurposeColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().purpose()));
        scheduledTable.setItems(scheduledTransfers);

        // Löschen gilt der zuletzt markierten Zeile: Markieren in einer Tabelle hebt die andere Markierung auf.
        standingTable.getSelectionModel().selectedItemProperty().addListener((o, old, row) -> {
            if (row != null) {
                scheduledTable.getSelectionModel().clearSelection();
            }
        });
        scheduledTable.getSelectionModel().selectedItemProperty().addListener((o, old, row) -> {
            if (row != null) {
                standingTable.getSelectionModel().clearSelection();
            }
        });
        // Doppelklick auf einen Dauerauftrag öffnet „Ändern“; nur auf Zeilen, nicht auf den Spaltenköpfen (dort passt
        // der Doppelklick auf die Spaltengrenze die Breite an)
        standingTable.setRowFactory(t -> {
            TableRow<StandingOrderRow> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2 && !row.isEmpty()
                        && !editButton.isDisabled()) {
                    onEdit();
                }
            });
            return row;
        });

        bindButtons();
        showEmpty();
    }

    private void bindButtons() {
        BooleanBinding noAccount = accountBox.valueProperty().isNull();
        BooleanBinding running = Bindings.createBooleanBinding(() -> actions.runningProperty().get(),
                actions.runningProperty());
        fetchButton.disableProperty().bind(noAccount.or(running));
        fetchAllButton.disableProperty().bind(Bindings.isEmpty(accountList).or(running));
        newButton.disableProperty().bind(noAccount.or(running).or(Bindings.createBooleanBinding(
                () -> !allows(BankJobs.STANDING_ORDER_NEW), accountBox.valueProperty())));
        editButton.disableProperty().bind(running.or(Bindings.createBooleanBinding(() -> {
            StandingOrderRow row = standingTable.getSelectionModel().getSelectedItem();
            return row == null || !row.canChange() || !allows(BankJobs.STANDING_ORDER_EDIT);
        }, standingTable.getSelectionModel().selectedItemProperty(), accountBox.valueProperty())));
        deleteButton.disableProperty().bind(running.or(Bindings.createBooleanBinding(() -> {
            StandingOrderRow order = standingTable.getSelectionModel().getSelectedItem();
            ScheduledTransferRow transfer = scheduledTable.getSelectionModel().getSelectedItem();
            if (order != null) {
                return !order.canDelete() || !allows(BankJobs.STANDING_ORDER_DELETE);
            }
            return transfer == null || !transfer.canDelete() || !allows(BankJobs.SCHEDULED_TRANSFER_DELETE);
        }, standingTable.getSelectionModel().selectedItemProperty(),
                scheduledTable.getSelectionModel().selectedItemProperty(), accountBox.valueProperty())));
    }

    // ---- Öffentliche Steuerung (MainController) -------------------------------------------

    /** Lädt Kontoliste und Bestand neu; das gewählte Konto bleibt, solange es existiert. */
    void reload() {
        AccountView selected = accountBox.getValue();
        selectAccount(selected == null ? null : selected.id());
    }

    /** Zeigt die Aufträge eines Kontos (aus dem Bereich "Konten"). */
    void showAccount(long accountId) {
        selectAccount(accountId);
    }

    // ---- Aktionen -------------------------------------------------------------------------

    @FXML
    private void onFetch() {
        AccountView account = accountBox.getValue();
        if (account != null) {
            actions.fetchOrders(window(), account, this::load);
        }
    }

    /** Alle Konten der Liste, je Bank-Zugang eine Sitzung (eine TAN). */
    @FXML
    private void onFetchAll() {
        actions.fetchAllOrders(window(), accountList.stream().map(AccountView::accessId).distinct().toList(), this::reload);
    }

    @FXML
    private void onNew() {
        AccountView account = accountBox.getValue();
        if (account != null) {
            actions.standingOrder(window(), account, null, this::load);
        }
    }

    @FXML
    private void onEdit() {
        AccountView account = accountBox.getValue();
        StandingOrderRow row = standingTable.getSelectionModel().getSelectedItem();
        if (account != null && row != null) {
            actions.standingOrder(window(), account, row, this::load);
        }
    }

    @FXML
    private void onDelete() {
        AccountView account = accountBox.getValue();
        if (account == null) {
            return;
        }
        StandingOrderRow order = standingTable.getSelectionModel().getSelectedItem();
        ScheduledTransferRow transfer = scheduledTable.getSelectionModel().getSelectedItem();
        if (order != null) {
            actions.deleteStandingOrder(window(), account, order, this::load);
        } else if (transfer != null) {
            actions.deleteScheduledTransfer(window(), account, transfer, this::load);
        }
    }

    // ---- Laden ----------------------------------------------------------------------------

    private void selectAccount(Long accountId) {
        updating = true;
        try {
            accountList.setAll(service.accounts());
            AccountView choice = accountList.stream().filter(a -> Objects.equals(a.id(), accountId)).findFirst()
                    .orElse(accountList.isEmpty() ? null : accountList.getFirst());
            accountBox.setValue(choice);
        } finally {
            updating = false;
        }
        load();
    }

    private void load() {
        AccountView account = accountBox.getValue();
        OrdersView view = account == null ? null : service.orders(account.id()).orElse(null);
        if (view == null) {
            showEmpty();
            return;
        }
        title.setText(view.account().displayName());
        subtitle.setText(view.account().accessName() + " · " + view.account().formattedIdentifier() + " · "
                + (view.fetchedAt() == null ? "noch nicht abgerufen" : "Stand " + DATE_TIME.format(view.fetchedAt())));
        standingOrders.setAll(view.standingOrders());
        scheduledTransfers.setAll(view.scheduledTransfers());
        String hint = view.fetchedAt() == null ? "Noch nicht abgerufen – „Abrufen“ holt den Bestand bei der Bank."
                : null;
        standingPlaceholder.setText(hint != null ? hint : !allows(BankJobs.STANDING_ORDERS)
                ? "Die Bank gibt die Daueraufträge dieses Kontos per FinTS nicht heraus." : "Keine Daueraufträge");
        scheduledPlaceholder.setText(hint != null ? hint : !allows(BankJobs.SCHEDULED_TRANSFERS)
                ? "Die Bank gibt die Terminüberweisungen dieses Kontos per FinTS nicht heraus."
                : "Keine Terminüberweisungen");
        countLabel.setText(count(standingOrders.size(), "Dauerauftrag", "Daueraufträge") + " · "
                + count(scheduledTransfers.size(), "Terminüberweisung", "Terminüberweisungen"));
    }

    private void showEmpty() {
        title.setText(accountList.isEmpty() ? "Keine Konten mit Daueraufträgen" : "");
        subtitle.setText(accountList.isEmpty()
                ? "Hier erscheinen FinTS-Konten, für die die Bank Daueraufträge oder Terminüberweisungen zulässt."
                : "");
        standingOrders.clear();
        scheduledTransfers.clear();
        standingPlaceholder.setText("");
        scheduledPlaceholder.setText("");
        countLabel.setText("");
    }

    private boolean allows(String job) {
        AccountView account = accountBox.getValue();
        return account != null && account.allows(job);
    }

    private void copied(String iban) {
        statusInfo.show("IBAN kopiert", Ibans.format(iban));
    }

    private Window window() {
        return standingTable.getScene() == null ? null : standingTable.getScene().getWindow();
    }

    private static String date(LocalDate date) {
        return date == null ? "" : DATE.format(date);
    }

    private static String count(int count, String one, String many) {
        return count == 1 ? "1 " + one : count + " " + many;
    }
}
