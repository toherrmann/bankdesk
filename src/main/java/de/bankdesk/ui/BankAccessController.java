package de.bankdesk.ui;

import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.Ibans;
import de.bankdesk.service.AccountService;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.BankAccessService;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.function.LongConsumer;

/**
 * Controller für {@code fxml/bankaccess.fxml} (Tab "Bank-Zugänge"): Zugänge verwalten und die
 * Konten des gewählten Zugangs mit Saldo anzeigen. Wird von Spring erzeugt (siehe
 * {@code FxApplication}), daher funktioniert Konstruktor-Injection. Enthält keine Fachlogik.
 */
@Component
public class BankAccessController {

    static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private final BankAccessService accessService;
    private final AccountService accountService;
    private final BankActions actions;
    private final DialogService dialogs;

    private final ObservableList<BankAccess> items = FXCollections.observableArrayList();
    private final ObservableList<AccountView> accounts = FXCollections.observableArrayList();

    private LongConsumer onOpenAccount = id -> { };
    private Runnable onDataChanged = () -> { };

    @FXML private Button editButton;
    @FXML private Button deleteButton;
    @FXML private Button refreshButton;
    @FXML private Button fetchBookingsButton;
    @FXML private Button showBookingsButton;
    @FXML private Button transferButton;

    @FXML private TableView<BankAccess> accessTable;
    @FXML private TableColumn<BankAccess, String> nameColumn;
    @FXML private TableColumn<BankAccess, String> bankCodeColumn;
    @FXML private TableColumn<BankAccess, String> userIdColumn;

    @FXML private Label emptyHint;
    @FXML private VBox detailBox;
    @FXML private Label detailTitle;
    @FXML private TextField nameField;
    @FXML private TextField bankCodeField;
    @FXML private TextField userIdField;
    @FXML private TextField fintsUrlField;

    @FXML private TableView<AccountView> accountTable;
    @FXML private TableColumn<AccountView, String> accountNameColumn;
    @FXML private TableColumn<AccountView, String> accountIbanColumn;
    @FXML private TableColumn<AccountView, BigDecimal> accountBalanceColumn;
    @FXML private TableColumn<AccountView, String> accountTimestampColumn;

    @FXML private Label countLabel;

    public BankAccessController(BankAccessService accessService, AccountService accountService,
                                BankActions actions, DialogService dialogs) {
        this.accessService = accessService;
        this.accountService = accountService;
        this.actions = actions;
        this.dialogs = dialogs;
    }

    /** Doppelklick auf ein Konto bzw. "Umsätze anzeigen": öffnet die Umsatzansicht. */
    void setOnOpenAccount(LongConsumer onOpenAccount) {
        this.onOpenAccount = onOpenAccount;
    }

    /** Zugänge oder Konten haben sich geändert (andere Ansichten neu laden). */
    void setOnDataChanged(Runnable onDataChanged) {
        this.onDataChanged = onDataChanged;
    }

    /** Wird vom FXMLLoader aufgerufen, nachdem die @FXML-Felder gesetzt sind. */
    @FXML
    private void initialize() {
        nameColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getName()));
        bankCodeColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getFormattedBankCode()));
        userIdColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getUserId()));
        accessTable.setItems(items);

        accountNameColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().displayName()));
        accountIbanColumn.setCellValueFactory(c -> new SimpleStringProperty(Ibans.format(c.getValue().iban())));
        accountBalanceColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().balance()));
        accountBalanceColumn.setCellFactory(c -> new AmountCell<>(AccountView::currency));
        accountTimestampColumn.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().balanceTimestamp() == null ? "" : TIMESTAMP.format(c.getValue().balanceTimestamp())));
        accountTable.setItems(accounts);
        accountTable.setRowFactory(t -> {
            TableRow<AccountView> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) {
                    onOpenAccount.accept(row.getItem().id());
                }
            });
            return row;
        });

        var noSelection = accessTable.getSelectionModel().selectedItemProperty().isNull();
        var busy = actions.runningProperty();
        var noAccount = accountTable.getSelectionModel().selectedItemProperty().isNull();
        editButton.disableProperty().bind(noSelection);
        deleteButton.disableProperty().bind(noSelection.or(busy));
        refreshButton.disableProperty().bind(noSelection.or(busy));
        fetchBookingsButton.disableProperty().bind(noSelection.or(busy));
        showBookingsButton.disableProperty().bind(noAccount);
        transferButton.disableProperty().bind(noAccount.or(busy));

        accessTable.getSelectionModel().selectedItemProperty()
                .addListener((obs, oldValue, selected) -> showDetails(selected));

        reload(null);
    }

    // ---- Aktionen -------------------------------------------------------------------------

    @FXML
    private void onNew() {
        dialogs.editAccess(window(), null).ifPresent(form -> {
            BankAccess saved = accessService.save(null, form);
            reload(saved.getId());
            onDataChanged.run();
        });
    }

    @FXML
    private void onEdit() {
        BankAccess selected = selectedAccess();
        if (selected == null) {
            return;
        }
        dialogs.editAccess(window(), selected).ifPresent(form -> {
            BankAccess saved = accessService.save(selected.getId(), form);
            reload(saved.getId());
            onDataChanged.run();
        });
    }

    @FXML
    private void onDelete() {
        BankAccess selected = selectedAccess();
        if (selected == null) {
            return;
        }
        boolean confirmed = dialogs.confirm(window(), "Zugang löschen", "Zugang löschen?",
                "Der Bank-Zugang „" + selected.getName() + "“ wird mit seinen Konten, Umsätzen und dem "
                        + "Überweisungsprotokoll aus BankDesk gelöscht. Bei der Bank bleibt alles unberührt.");
        if (confirmed) {
            accessService.delete(selected.getId());
            reload(null);
            onDataChanged.run();
        }
    }

    @FXML
    private void onRefreshBalances() {
        synchronize(false);
    }

    @FXML
    private void onFetchBookings() {
        synchronize(true);
    }

    @FXML
    private void onShowBookings() {
        AccountView account = accountTable.getSelectionModel().getSelectedItem();
        if (account != null) {
            onOpenAccount.accept(account.id());
        }
    }

    @FXML
    private void onTransfer() {
        AccountView account = accountTable.getSelectionModel().getSelectedItem();
        actions.transfer(window(), account == null ? null : account.id(), this::afterBankCall);
    }

    private void synchronize(boolean withBookings) {
        BankAccess selected = selectedAccess();
        if (selected != null) {
            actions.synchronize(window(), selected.getId(), withBookings, this::afterBankCall);
        }
    }

    private void afterBankCall() {
        refreshAccounts();
        onDataChanged.run();
    }

    // ---- Hilfsmethoden --------------------------------------------------------------------

    /** Lädt die Konten des gewählten Zugangs neu (z. B. nach einem Abruf). */
    void refreshAccounts() {
        BankAccess selected = selectedAccess();
        Long selectedAccount = accountTable.getSelectionModel().getSelectedItem() == null ? null
                : accountTable.getSelectionModel().getSelectedItem().id();
        accounts.setAll(selected == null ? java.util.List.of() : accountService.accounts(selected.getId()));
        if (selectedAccount != null) {
            accounts.stream().filter(a -> a.id() == selectedAccount).findFirst()
                    .ifPresent(a -> accountTable.getSelectionModel().select(a));
        }
    }

    /** Lädt alle Zugänge neu und wählt den mit der angegebenen ID aus (falls vorhanden). */
    void reload(Long selectId) {
        items.setAll(accessService.findAll());
        countLabel.setText(items.size() + (items.size() == 1 ? " Bank-Zugang" : " Bank-Zugänge"));

        accessTable.getSelectionModel().clearSelection();
        if (selectId != null) {
            items.stream()
                    .filter(a -> selectId.equals(a.getId()))
                    .findFirst()
                    .ifPresent(a -> accessTable.getSelectionModel().select(a));
        }
        showDetails(accessTable.getSelectionModel().getSelectedItem());
    }

    private void showDetails(BankAccess access) {
        boolean hasSelection = access != null;
        detailBox.setVisible(hasSelection);
        detailBox.setManaged(hasSelection);
        emptyHint.setVisible(!hasSelection);
        emptyHint.setManaged(!hasSelection);

        if (hasSelection) {
            detailTitle.setText(access.getName());
            nameField.setText(access.getName());
            bankCodeField.setText(access.getFormattedBankCode());
            userIdField.setText(access.getUserId());
            fintsUrlField.setText(access.getFintsUrl());
        }
        refreshAccounts();
    }

    private BankAccess selectedAccess() {
        return accessTable.getSelectionModel().getSelectedItem();
    }

    private Window window() {
        return accessTable.getScene().getWindow();
    }
}
