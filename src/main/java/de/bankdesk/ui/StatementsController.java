package de.bankdesk.ui;

import de.bankdesk.service.AccountView;
import de.bankdesk.service.StatementRow;
import de.bankdesk.service.StatementService;
import de.bankdesk.service.StatementsView;
import javafx.beans.binding.Bindings;
import javafx.beans.binding.BooleanBinding;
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
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Objects;

/**
 * Controller für {@code fxml/statements.fxml} (Bereich "Kontoauszüge"): archivierte PDF-Auszüge eines Kontos. Abrufen
 * läuft über {@link BankActions}; Öffnen zeigt die Datei im Standard-PDF-Programm (über {@link BrowserOpener}, also
 * die {@code HostServices} von JavaFX). Enthält keine Fachlogik.
 */
@Component
@Slf4j
public class StatementsController {

    static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");
    static final DateTimeFormatter DATE_TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy HH:mm");

    private final StatementService service;
    private final BankActions actions;
    private final StatusInfo statusInfo;
    private final ObjectProvider<BrowserOpener> opener;

    private final ObservableList<AccountView> accountList = FXCollections.observableArrayList();
    private final ObservableList<StatementRow> statements = FXCollections.observableArrayList();
    /** Unterdrückt das Neuladen, während die Kontoliste neu befüllt wird. */
    private boolean updating;

    @FXML private ComboBox<AccountView> accountBox;
    @FXML private Label title;
    @FXML private Label subtitle;
    @FXML private Label countLabel;
    @FXML private Button fetchButton;
    @FXML private Button fetchAllButton;
    @FXML private Button openButton;
    @FXML private Button folderButton;
    @FXML private TableView<StatementRow> statementTable;
    @FXML private Label placeholder;
    @FXML private TableColumn<StatementRow, String> numberColumn;
    @FXML private TableColumn<StatementRow, String> periodColumn;
    @FXML private TableColumn<StatementRow, String> createdColumn;
    @FXML private TableColumn<StatementRow, String> fetchedColumn;
    @FXML private TableColumn<StatementRow, String> sizeColumn;
    @FXML private TableColumn<StatementRow, String> fileColumn;

    public StatementsController(StatementService service, BankActions actions, StatusInfo statusInfo,
                                ObjectProvider<BrowserOpener> opener) {
        this.service = service;
        this.actions = actions;
        this.statusInfo = statusInfo;
        this.opener = opener;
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

        numberColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().label()));
        periodColumn.setCellValueFactory(c -> new SimpleStringProperty(period(c.getValue())));
        createdColumn.setCellValueFactory(c -> new SimpleStringProperty(date(c.getValue().createdDate())));
        fetchedColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().fetchedAt() == null ? ""
                : DATE_TIME.format(c.getValue().fetchedAt())));
        sizeColumn.setCellValueFactory(c -> new SimpleStringProperty(size(c.getValue().size())));
        fileColumn.setCellValueFactory(c -> new SimpleStringProperty(fileName(c.getValue().filePath())));
        statementTable.setItems(statements);
        // Doppelklick auf einen Auszug öffnet ihn; nur auf Zeilen, nicht auf den Spaltenköpfen (dort passt der
        // Doppelklick auf die Spaltengrenze die Breite an)
        statementTable.setRowFactory(t -> {
            TableRow<StatementRow> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getButton() == MouseButton.PRIMARY && e.getClickCount() == 2 && !row.isEmpty()) {
                    onOpen();
                }
            });
            return row;
        });

        BooleanBinding noAccount = accountBox.valueProperty().isNull();
        BooleanBinding running = Bindings.createBooleanBinding(() -> actions.runningProperty().get(),
                actions.runningProperty());
        fetchButton.disableProperty().bind(noAccount.or(running));
        fetchAllButton.disableProperty().bind(Bindings.isEmpty(accountList).or(running));
        openButton.disableProperty().bind(statementTable.getSelectionModel().selectedItemProperty().isNull());
        folderButton.disableProperty().bind(noAccount);
        showEmpty();
    }

    // ---- Öffentliche Steuerung (MainController) -------------------------------------------

    /** Lädt Kontoliste und Auszüge neu; das gewählte Konto bleibt, solange es existiert. */
    void reload() {
        AccountView selected = accountBox.getValue();
        selectAccount(selected == null ? null : selected.id());
    }

    /** Zeigt die Auszüge eines Kontos (aus dem Bereich "Konten"). */
    void showAccount(long accountId) {
        selectAccount(accountId);
    }

    // ---- Aktionen -------------------------------------------------------------------------

    @FXML
    private void onFetch() {
        AccountView account = accountBox.getValue();
        if (account != null) {
            actions.fetchStatements(window(), account, this::load);
        }
    }

    /** Alle Konten der Liste, je Bank-Zugang eine Sitzung (eine TAN). */
    @FXML
    private void onFetchAll() {
        actions.fetchAllStatements(window(), accountList.stream().map(AccountView::accessId).distinct().toList(), this::reload);
    }

    @FXML
    private void onOpen() {
        StatementRow row = statementTable.getSelectionModel().getSelectedItem();
        if (row == null) {
            return;
        }
        try {
            open(service.file(row.id()));
        } catch (RuntimeException e) {
            statusInfo.warn("Kontoauszug nicht gefunden", e.getMessage());
        }
    }

    @FXML
    private void onOpenFolder() {
        AccountView account = accountBox.getValue();
        if (account == null) {
            return;
        }
        try {
            open(service.folder(account.id()));
        } catch (RuntimeException e) {
            statusInfo.warn("Ordner nicht verfügbar", e.getMessage());
        }
    }

    private void open(Path path) {
        BrowserOpener browser = opener.getIfAvailable();
        if (browser == null) {
            statusInfo.warn("Öffnen nicht möglich", "Die Datei liegt unter " + path);
            return;
        }
        // Nur der Ort im Archiv; der Pfad enthält die eigene IBAN, keine Zugangsdaten.
        browser.open(path.toUri());
    }

    // ---- Anzeige --------------------------------------------------------------------------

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
        StatementsView view = account == null ? null : service.statements(account.id()).orElse(null);
        if (view == null) {
            showEmpty();
            return;
        }
        title.setText(view.account().displayName());
        subtitle.setText(view.account().accessName() + " · " + view.account().formattedIdentifier() + " · "
                + (view.fetchedAt() == null ? "noch nicht abgerufen" : "Stand " + DATE_TIME.format(view.fetchedAt())));
        statements.setAll(view.statements());
        placeholder.setText(view.fetchedAt() == null
                ? "Noch nicht abgerufen – „Abrufen“ holt neue Kontoauszüge bei der Bank."
                : "Keine Kontoauszüge archiviert.");
        long pending = view.statements().stream().filter(StatementRow::receiptPending).count();
        countLabel.setText((statements.size() == 1 ? "1 Kontoauszug" : statements.size() + " Kontoauszüge")
                + (pending == 0 ? "" : " · " + (pending == 1 ? "1 Quittung" : pending + " Quittungen")
                + " beim nächsten Abruf"));
    }

    private void showEmpty() {
        title.setText(accountList.isEmpty() ? "Keine Konten mit elektronischen Kontoauszügen" : "");
        subtitle.setText(accountList.isEmpty()
                ? "Hier erscheinen FinTS-Konten, für die die Bank Kontoauszüge als PDF bereitstellt." : "");
        statements.clear();
        placeholder.setText("");
        countLabel.setText("");
    }

    private Window window() {
        return statementTable.getScene() == null ? null : statementTable.getScene().getWindow();
    }

    private static String period(StatementRow row) {
        if (row.startDate() == null && row.endDate() == null) {
            return "";
        }
        return date(row.startDate()) + " – " + date(row.endDate());
    }

    private static String date(LocalDate date) {
        return date == null ? "" : DATE.format(date);
    }

    static String size(long bytes) {
        if (bytes < 1024) {
            return bytes + " B";
        }
        if (bytes < 1024 * 1024) {
            return Math.round(bytes / 1024.0) + " KB";
        }
        return String.format(Locale.GERMANY, "%.1f MB", bytes / (1024.0 * 1024.0));
    }

    private static String fileName(String relativePath) {
        int slash = relativePath == null ? -1 : relativePath.lastIndexOf('/');
        return slash < 0 ? Objects.requireNonNullElse(relativePath, "") : relativePath.substring(slash + 1);
    }
}
