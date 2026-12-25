package de.bankdesk.ui;

import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.Ibans;
import de.bankdesk.service.AccountService;
import de.bankdesk.service.AccountView;
import de.bankdesk.service.BalanceTotals;
import de.bankdesk.service.BankAccessService;
import de.bankdesk.service.ChartOfAccountsService;
import de.bankdesk.service.LedgerAccountService;
import de.bankdesk.service.ValidationException;
import de.bankdesk.service.ChartOfAccountsView;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
import javafx.beans.property.SimpleObjectProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.ContextMenu;
import javafx.scene.control.Label;
import javafx.scene.control.MenuItem;
import javafx.scene.control.TableCell;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableRow;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.control.cell.ComboBoxTableCell;
import javafx.scene.control.cell.TextFieldTableCell;
import javafx.util.converter.DefaultStringConverter;
import javafx.stage.Window;
import org.kordamp.ikonli.javafx.FontIcon;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.List;
import java.util.function.LongConsumer;

/**
 * Controller für {@code fxml/accounts.fxml} (Bereich "Konten"): Konten mit Saldo, gefiltert über die
 * Selectbox "Bank-Zugang" (ohne Auswahl alle Konten aller Zugänge), darunter die Summe der Salden
 * ({@link BalanceTotals}). Abrufe gelten dem gefilterten Zugang, ohne Filter dem Zugang des markierten Kontos.
 * Enthält keine Fachlogik.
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

    /** Eintrag der Kontenplan-Auswahl in der Tabelle; {@code id == null} steht für "kein Kontenplan". */
    record ChartChoice(Long id, String name) {
        static final ChartChoice NONE = new ChartChoice(null, null);

        @Override
        public String toString() {
            return id == null ? "(kein)" : name;
        }
    }

    private final BankAccessService accessService;
    private final AccountService accountService;
    private final ChartOfAccountsService chartService;
    private final LedgerAccountService ledgerAccountService;
    private final BankActions actions;
    private final StatusInfo statusInfo;

    private final ObservableList<AccountView> accounts = FXCollections.observableArrayList();
    private final ObservableList<ChartChoice> chartChoices = FXCollections.observableArrayList();
    private LongConsumer onOpenAccount = id -> { };
    private LongConsumer onOpenDepot = id -> { };
    private LongConsumer onOpenOrders = id -> { };
    private LongConsumer onOpenStatements = id -> { };
    private Runnable onDataChanged = () -> { };
    /** Unterdrückt das Neuladen der Konten, während die Selectbox neu befüllt wird. */
    private boolean updatingChoices;

    @FXML private Button roundCallButton;
    @FXML private Button refreshButton;
    @FXML private Button fetchBookingsButton;
    @FXML private Button showBookingsButton;
    @FXML private Button transferButton;
    @FXML private ComboBox<AccessChoice> accessBox;
    @FXML private Label countLabel;
    @FXML private Label totalsLabel;
    @FXML private Label title;
    @FXML private Label subtitle;

    @FXML private TableView<AccountView> accountTable;
    @FXML private TableColumn<AccountView, String> accessColumn;
    @FXML private TableColumn<AccountView, String> nameColumn;
    @FXML private TableColumn<AccountView, String> ibanColumn;
    @FXML private TableColumn<AccountView, BigDecimal> balanceColumn;
    @FXML private TableColumn<AccountView, String> timestampColumn;
    @FXML private TableColumn<AccountView, ChartChoice> chartColumn;
    @FXML private TableColumn<AccountView, String> ledgerColumn;

    public AccountsController(BankAccessService accessService, AccountService accountService,
                              ChartOfAccountsService chartService, LedgerAccountService ledgerAccountService,
                              BankActions actions, StatusInfo statusInfo) {
        this.accessService = accessService;
        this.accountService = accountService;
        this.chartService = chartService;
        this.ledgerAccountService = ledgerAccountService;
        this.actions = actions;
        this.statusInfo = statusInfo;
    }

    /** "Umsätze anzeigen" bzw. Doppelklick auf ein Konto: öffnet die Umsatzansicht. */
    void setOnOpenAccount(LongConsumer onOpenAccount) {
        this.onOpenAccount = onOpenAccount;
    }

    /** "Depot anzeigen" bzw. Doppelklick auf ein Depot: öffnet den Bereich "Depot". */
    void setOnOpenDepot(LongConsumer onOpenDepot) {
        this.onOpenDepot = onOpenDepot;
    }

    /** "Daueraufträge anzeigen" im Kontextmenü: öffnet den Bereich "Daueraufträge" mit dem Konto. */
    void setOnOpenOrders(LongConsumer onOpenOrders) {
        this.onOpenOrders = onOpenOrders;
    }

    /** "Kontoauszüge anzeigen" im Kontextmenü: öffnet den Bereich "Kontoauszüge" mit dem Konto. */
    void setOnOpenStatements(LongConsumer onOpenStatements) {
        this.onOpenStatements = onOpenStatements;
    }

    /** Ein Abruf oder eine Überweisung hat Daten geändert (andere Ansichten neu laden). */
    void setOnDataChanged(Runnable onDataChanged) {
        this.onDataChanged = onDataChanged;
    }

    @FXML
    private void initialize() {
        accessColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().accessName()));
        nameColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().displayName()));
        ibanColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().identifier()));
        ibanColumn.setCellFactory(c -> new IbanCell<>(value -> statusInfo.show(
                copiedLabel(value), Ibans.formatIdentifier(value))));
        balanceColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().balance()));
        balanceColumn.setCellFactory(c -> new AmountCell<>(AccountView::currency));
        timestampColumn.setCellValueFactory(c -> new SimpleStringProperty(
                c.getValue().balanceTimestamp() == null ? "" : TIMESTAMP.format(c.getValue().balanceTimestamp())));
        chartColumn.setCellValueFactory(c -> new SimpleObjectProperty<>(c.getValue().chartOfAccountsId() == null
                ? ChartChoice.NONE : new ChartChoice(c.getValue().chartOfAccountsId(), c.getValue().chartOfAccountsName())));
        chartColumn.setCellFactory(ComboBoxTableCell.forTableColumn(chartChoices));
        chartColumn.setOnEditCommit(e -> assignChart(e.getRowValue(), e.getNewValue()));
        ledgerColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().ledgerAccountNumber()));
        ledgerColumn.setCellFactory(c -> new LedgerAccountCell(ledgerAccountService));
        ledgerColumn.setOnEditCommit(e -> assignLedgerAccount(e.getRowValue(), e.getNewValue()));
        // Nur Kontenplan und Sachkonto sind editierbar (Doppelklick öffnet sonst die Umsätze).
        accountTable.setEditable(true);
        accountTable.getColumns()
                .forEach(column -> column.setEditable(column == chartColumn || column == ledgerColumn));
        accountTable.setItems(accounts);
        accountTable.setRowFactory(t -> {
            TableRow<AccountView> row = new TableRow<>();
            MenuItem refetch = new MenuItem("Gesamte Umsatzhistorie neu abrufen …", new FontIcon("fas-history"));
            refetch.setId("refetchHistoryItem");
            refetch.disableProperty().bind(actions.runningProperty());
            refetch.setOnAction(e -> actions.refetchHistory(window(), row.getItem(), this::afterBankCall));
            MenuItem orders = new MenuItem("Daueraufträge anzeigen", new FontIcon("fas-redo-alt"));
            orders.setId("showOrdersItem");
            orders.setOnAction(e -> onOpenOrders.accept(row.getItem().id()));
            MenuItem statements = new MenuItem("Kontoauszüge anzeigen", new FontIcon("fas-file-pdf"));
            statements.setId("showStatementsItem");
            statements.setOnAction(e -> onOpenStatements.accept(row.getItem().id()));
            ContextMenu menu = new ContextMenu(refetch, orders, statements);
            // Nur für Konten, bei denen die Bank Daueraufträge/Terminüberweisungen bzw. Kontoauszüge zulässt
            menu.setOnShowing(e -> {
                orders.setVisible(row.getItem() != null
                        && de.bankdesk.service.StandingOrderService.supportsOrders(row.getItem()));
                statements.setVisible(row.getItem() != null
                        && de.bankdesk.service.StatementService.supportsStatements(row.getItem()));
            });
            row.contextMenuProperty().bind(Bindings.when(row.emptyProperty())
                    .then((ContextMenu) null).otherwise(menu));
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty() && !ignoresDoubleClick(e.getPickResult().getIntersectedNode())) {
                    open(row.getItem());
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
        roundCallButton.disableProperty().bind(busy);
        refreshButton.disableProperty().bind(noTargetAccess.or(busy));
        fetchBookingsButton.disableProperty().bind(noTargetAccess.or(busy));
        showBookingsButton.disableProperty().bind(noAccount);
        accountTable.getSelectionModel().selectedItemProperty().addListener((o, old, account) ->
                showBookingsButton.setText(account != null && account.isDepot() ? "Depot anzeigen"
                        : "Umsätze anzeigen"));
        transferButton.disableProperty().bind(noAccount.or(busy));

        reload();
    }

    // ---- Öffentliche Steuerung (MainController) -------------------------------------------

    /** Lädt Zugänge, Kontenpläne und Konten neu; der Filter bleibt, solange der Zugang existiert. */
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
    private void onRoundCall() {
        actions.synchronizeAll(window(), this::afterBankCall);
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
        AccountView account = selectedAccount();
        if (account != null) {
            open(account);
        }
    }

    /** Depots öffnen den Bereich "Depot", alle anderen Konten die Umsätze. */
    private void open(AccountView account) {
        if (account.isDepot()) {
            onOpenDepot.accept(account.id());
        } else {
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

    /** Ordnet dem Konto den gewählten Kontenplan zu und lädt neu (andere Bezeichnungen in den Umsätzen). */
    private void assignChart(AccountView account, ChartChoice choice) {
        chartService.assignChart(account.id(), choice == null ? null : choice.id());
        refreshAccounts();
        onDataChanged.run();
    }

    /** Setzt das Sachkonto des Bankkontos (Gegenkonto im DATEV-Export); ungültige Eingaben meldet die Statusleiste. */
    private void assignLedgerAccount(AccountView account, String input) {
        try {
            chartService.assignLedgerAccount(account.id(), input);
        } catch (ValidationException e) {
            statusInfo.warn("Sachkonto nicht gespeichert", String.join("\n", e.errors()));
        }
        refreshAccounts();
    }

    private void afterBankCall() {
        refreshAccounts();
        onDataChanged.run();
    }

    // ---- Hilfsmethoden --------------------------------------------------------------------

    /** Füllt die Selectbox und die Kontenplan-Auswahl neu und wählt den Zugang mit der ID aus, sonst "Alle". */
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
        List<ChartChoice> charts = new ArrayList<>();
        charts.add(ChartChoice.NONE);
        for (ChartOfAccountsView chart : chartService.charts()) {
            charts.add(new ChartChoice(chart.id(), chart.name()));
        }
        chartChoices.setAll(charts);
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
        BalanceTotals totals = BalanceTotals.of(accounts);
        totalsLabel.setText(totals.text());
        totalsLabel.getStyleClass().remove("negative");
        if (totals.negative()) {
            totalsLabel.getStyleClass().add("negative");
        }
        if (all) {
            title.setText("Alle Bank-Zugänge");
            subtitle.setText("Konten aller Bank-Zugänge");
        } else {
            title.setText(choice.access().getName());
            subtitle.setText(accessSubtitle(choice.access()));
        }

        if (selected != null) {
            accounts.stream().filter(a -> a.id() == selected.id()).findFirst()
                    .ifPresent(a -> accountTable.getSelectionModel().select(a));
        }
    }

    /** Untertitel eines Zugangs: bei FinTS BLZ und Benutzerkennung, bei PSD2 die Bank (PSD2 hat beides nicht). */
    static String accessSubtitle(BankAccess access) {
        if (access.isAmazon()) {
            return "Amazon-Bestellungen · amazon.de";
        }
        if (access.isPsd2()) {
            String bank = access.getPsd2AspspName();
            return "PSD2 über Enable Banking" + (bank == null || bank.isBlank() ? "" : " · " + bank);
        }
        return "BLZ " + access.getFormattedBankCode() + " · Benutzerkennung "
                + (access.getUserId() == null ? "" : access.getUserId());
    }

    /** Hinweis nach dem Kopieren der Kennung: IBAN, Kartennummer oder (PSD2 ohne IBAN) Kennung. */
    static String copiedLabel(String value) {
        if (Ibans.isValid(value)) {
            return "IBAN kopiert";
        }
        return Ibans.isDigits(value) ? "Kartennummer kopiert" : "Kennung kopiert";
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

    /** Sachkonto: Eingabe der Nummer, Anzeige mit Bezeichnung aus dem Kontenplan. */
    private static final class LedgerAccountCell extends TextFieldTableCell<AccountView, String> {

        private final LedgerAccountService ledgerAccounts;

        LedgerAccountCell(LedgerAccountService ledgerAccounts) {
            super(new DefaultStringConverter());
            this.ledgerAccounts = ledgerAccounts;
        }

        @Override
        public void startEdit() {
            super.startEdit();
            // Buchstaben statt Nummer: Vorschlagsliste aus dem Kontenplan des Bankkontos
            if (isEditing() && getGraphic() instanceof TextField field) {
                LedgerAccountSuggest.attach(field, text -> {
                    AccountView account = getTableRow() == null ? null : getTableRow().getItem();
                    return ledgerAccounts.search(account == null ? null : account.chartOfAccountsId(), text);
                });
            }
        }

        @Override
        public void updateItem(String item, boolean empty) {
            super.updateItem(item, empty);
            if (!empty && !isEditing() && getTableRow() != null && getTableRow().getItem() != null) {
                setText(getTableRow().getItem().ledgerAccountLabel());
            }
        }
    }

    /**
     * Doppelklick in der Kontenplan- oder Sachkonto-Spalte (Eingabe) oder auf einen Button (IBAN kopieren) öffnet
     * nichts.
     */
    private boolean ignoresDoubleClick(Node node) {
        for (Node n = node; n != null; n = n.getParent()) {
            if (n instanceof Button) {
                return true;
            }
            if (n instanceof TableCell<?, ?> cell) {
                return cell.getTableColumn() == chartColumn || cell.getTableColumn() == ledgerColumn;
            }
        }
        return false;
    }

    private AccountView selectedAccount() {
        return accountTable.getSelectionModel().getSelectedItem();
    }

    private Window window() {
        return accountTable.getScene().getWindow();
    }
}
