package de.bankdesk.ui;

import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.Ibans;
import de.bankdesk.service.AccountService;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.BankAccessService;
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
import javafx.stage.Window;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongConsumer;

/**
 * Controller für {@code fxml/accounts.fxml} (Bereich "Konten"): Konten mit Saldo, gefiltert über die
 * Selectbox "Bank-Zugang" (ohne Auswahl alle Konten aller Zugänge). Abrufe gelten dem gefilterten
 * Zugang, ohne Filter dem Zugang des markierten Kontos. Enthält keine Fachlogik.
 */
@Component
public class AccountsController {

    static final DateTimeFormatter TIMESTAMP = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    /** Eintrag der Selectbox; {@code access == null} steht für "Alle Bank-Zugänge". */
    record AccessChoice(BankAccess access) {
        static final AccessChoice ALL = new AccessChoice(null);

        Long accessId() {
            return access == null ? null : access.getId();
        }

        @Override
        public String toString() {
            return access == null ? "Alle Bank-Zugänge" : access.getName();
        }
    }

    private final BankAccessService accessService;
    private final AccountService accountService;
    private final BankActions actions;

    private final ObservableList<AccountView> accounts = FXCollections.observableArrayList();
    private LongConsumer onOpenAccount = id -> { };
    private Runnable onDataChanged = () -> { };
    /** Unterdrückt das Neuladen der Konten, während die Selectbox neu befüllt wird. */
    private boolean updatingChoices;

    @FXML private Button refreshButton;
    @FXML private Button fetchBookingsButton;
    @FXML private Button showBookingsButton;
    @FXML private Button transferButton;
    @FXML private ComboBox<AccessChoice> accessBox;
    @FXML private Label countLabel;
    @FXML private Label title;
    @FXML private Label subtitle;

    @FXML private TableView<AccountView> accountTable;
    @FXML private TableColumn<AccountView, String> accessColumn;
    @FXML private TableColumn<AccountView, String> nameColumn;
    @FXML private TableColumn<AccountView, String> ibanColumn;
    @FXML private TableColumn<AccountView, BigDecimal> balanceColumn;
    @FXML private TableColumn<AccountView, String> timestampColumn;

    public AccountsController(BankAccessService accessService, AccountService accountService, BankActions actions) {
        this.accessService = accessService;
        this.accountService = accountService;
        this.actions = actions;
    }

    /** "Umsätze anzeigen" bzw. Doppelklick auf ein Konto: öffnet die Umsatzansicht. */
    void setOnOpenAccount(LongConsumer onOpenAccount) {
        this.onOpenAccount = onOpenAccount;
    }

    /** Ein Abruf oder eine Überweisung hat Daten geändert (andere Ansichten neu laden). */
    void setOnDataChanged(Runnable onDataChanged) {
        this.onDataChanged = onDataChanged;
    }

    @FXML
    private void initialize() {
        accessColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().accessName()));
        nameColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().displayName()));
        ibanColumn.setCellValueFactory(c -> new SimpleStringProperty(Ibans.format(c.getValue().iban())));
        balanceColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().balance()));
        balanceColumn.setCellFactory(c -> new AmountCell<>(AccountView::currency));
        timestampColumn.setCellValueFactory(c -> new SimpleStringProperty(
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

        accessBox.valueProperty().addListener((o, oldChoice, choice) -> {
            if (!updatingChoices) {
                refreshAccounts();
            }
        });

        var busy = actions.runningProperty();
        var noAccount = accountTable.getSelectionModel().selectedItemProperty().isNull();
        BooleanBinding noTargetAccess = Bindings.createBooleanBinding(() -> targetAccessId() == null,
                accessBox.valueProperty(), accountTable.getSelectionModel().selectedItemProperty());
        refreshButton.disableProperty().bind(noTargetAccess.or(busy));
        fetchBookingsButton.disableProperty().bind(noTargetAccess.or(busy));
        showBookingsButton.disableProperty().bind(noAccount);
        transferButton.disableProperty().bind(noAccount.or(busy));

        reload();
    }

    // ---- Öffentliche Steuerung (MainController) -------------------------------------------

    /** Lädt Zugänge und Konten neu; der Filter bleibt, solange der Zugang existiert. */
    void reload() {
        loadChoices(filterAccessId());
        refreshAccounts();
    }

    /** Setzt den Filter auf "Alle Bank-Zugänge" und lädt neu (beim Wechsel in den Bereich "Konten"). */
    void showAll() {
        loadChoices(null);
        refreshAccounts();
    }

    /** Zeigt die Konten eines Zugangs (Filter auf diesen Zugang). */
    void showAccess(long accessId) {
        loadChoices(accessId);
        refreshAccounts();
    }

    // ---- Aktionen -------------------------------------------------------------------------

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
        AccountView account = selectedAccount();
        if (account != null) {
            onOpenAccount.accept(account.id());
        }
    }

    @FXML
    private void onTransfer() {
        AccountView account = selectedAccount();
        actions.transfer(window(), account == null ? null : account.id(), this::afterBankCall);
    }

    private void synchronize(boolean withBookings) {
        Long accessId = targetAccessId();
        if (accessId != null) {
            actions.synchronize(window(), accessId, withBookings, this::afterBankCall);
        }
    }

    private void afterBankCall() {
        refreshAccounts();
        onDataChanged.run();
    }

    // ---- Hilfsmethoden --------------------------------------------------------------------

    /** Füllt die Selectbox neu und wählt den Zugang mit der ID aus, sonst "Alle". */
    private void loadChoices(Long selectAccessId) {
        List<AccessChoice> choices = new ArrayList<>();
        choices.add(AccessChoice.ALL);
        AccessChoice selected = AccessChoice.ALL;
        for (BankAccess access : accessService.findAll()) {
            AccessChoice choice = new AccessChoice(access);
            choices.add(choice);
            if (selectAccessId != null && selectAccessId.equals(access.getId())) {
                selected = choice;
            }
        }
        updatingChoices = true;
        try {
            accessBox.getItems().setAll(choices);
            accessBox.setValue(selected);
        } finally {
            updatingChoices = false;
        }
    }

    /** Lädt die Konten gemäß Filter neu und behält die Kontoauswahl bei. */
    private void refreshAccounts() {
        AccountView selected = selectedAccount();
        AccessChoice choice = accessBox.getValue();
        boolean all = choice == null || choice.access() == null;

        accounts.setAll(all ? accountService.allAccounts() : accountService.accounts(choice.accessId()));
        accessColumn.setVisible(all);
        countLabel.setText(accounts.size() == 1 ? "1 Konto" : accounts.size() + " Konten");
        if (all) {
            title.setText("Alle Bank-Zugänge");
            subtitle.setText("Konten aller Bank-Zugänge");
        } else {
            title.setText(choice.access().getName());
            subtitle.setText("BLZ " + choice.access().getFormattedBankCode() + " · Benutzerkennung "
                    + choice.access().getUserId());
        }

        if (selected != null) {
            accounts.stream().filter(a -> a.id() == selected.id()).findFirst()
                    .ifPresent(a -> accountTable.getSelectionModel().select(a));
        }
    }

    private Long filterAccessId() {
        AccessChoice choice = accessBox.getValue();
        return choice == null ? null : choice.accessId();
    }

    /** Zugang für Abrufe: der gefilterte, sonst der des markierten Kontos. */
    private Long targetAccessId() {
        Long filtered = filterAccessId();
        if (filtered != null) {
            return filtered;
        }
        AccountView account = selectedAccount();
        return account == null ? null : account.accessId();
    }

    private AccountView selectedAccount() {
        return accountTable.getSelectionModel().getSelectedItem();
    }

    private Window window() {
        return accountTable.getScene().getWindow();
    }
}
