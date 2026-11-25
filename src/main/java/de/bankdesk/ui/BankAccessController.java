package de.bankdesk.ui;

import de.bankdesk.domain.BankAccess;
import de.bankdesk.fints.BankConnector;
import de.bankdesk.fints.UserCancelledException;
import de.bankdesk.repo.BankAccessRepository;
import javafx.beans.property.BooleanProperty;
import javafx.beans.property.SimpleBooleanProperty;
import javafx.beans.property.SimpleStringProperty;
import javafx.collections.FXCollections;
import javafx.collections.ObservableList;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Alert;
import javafx.scene.control.Button;
import javafx.scene.control.ButtonType;
import javafx.scene.control.Label;
import javafx.scene.control.TableColumn;
import javafx.scene.control.TableView;
import javafx.scene.control.TextField;
import javafx.scene.layout.VBox;
import javafx.stage.Window;
import org.springframework.stereotype.Component;

import java.util.Arrays;

/**
 * Controller für {@code fxml/bankaccess.fxml}. Wird von Spring erzeugt (siehe
 * {@code FxApplication}), daher funktioniert Konstruktor-Injection.
 */
@Component
public class BankAccessController {

    private final BankAccessRepository accessRepository;
    private final BankConnector connector;
    private final DialogService dialogs;

    private final ObservableList<BankAccess> items = FXCollections.observableArrayList();
    private final BooleanProperty testRunning = new SimpleBooleanProperty(false);

    @FXML private Button editButton;
    @FXML private Button deleteButton;
    @FXML private Button testButton;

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

    @FXML private Label countLabel;

    public BankAccessController(BankAccessRepository accessRepository,
                                BankConnector connector,
                                DialogService dialogs) {
        this.accessRepository = accessRepository;
        this.connector = connector;
        this.dialogs = dialogs;
    }

    /** Wird vom FXMLLoader aufgerufen, nachdem die @FXML-Felder gesetzt sind. */
    @FXML
    private void initialize() {
        nameColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getName()));
        bankCodeColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getFormattedBankCode()));
        userIdColumn.setCellValueFactory(c -> new SimpleStringProperty(c.getValue().getUserId()));
        accessTable.setItems(items);

        var noSelection = accessTable.getSelectionModel().selectedItemProperty().isNull();
        editButton.disableProperty().bind(noSelection);
        deleteButton.disableProperty().bind(noSelection);
        testButton.disableProperty().bind(noSelection.or(testRunning));

        accessTable.getSelectionModel().selectedItemProperty()
                .addListener((obs, oldValue, selected) -> showDetails(selected));

        reload(null);
    }

    // ---- Aktionen -------------------------------------------------------------------------

    @FXML
    private void onNew() {
        dialogs.editAccess(window(), null).ifPresent(access -> {
            BankAccess saved = accessRepository.save(access);
            reload(saved.getId());
        });
    }

    @FXML
    private void onEdit() {
        BankAccess selected = accessTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        dialogs.editAccess(window(), selected).ifPresent(access -> {
            BankAccess saved = accessRepository.save(access);
            reload(saved.getId());
        });
    }

    @FXML
    private void onDelete() {
        BankAccess selected = accessTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        Alert confirm = new Alert(Alert.AlertType.CONFIRMATION,
                "Der Bank-Zugang „" + selected.getName() + "“ wird gelöscht. "
                        + "Bankdaten bei der Bank bleiben unberührt.",
                ButtonType.OK, ButtonType.CANCEL);
        confirm.initOwner(window());
        confirm.setTitle("Zugang löschen");
        confirm.setHeaderText("Zugang löschen?");
        confirm.showAndWait()
                .filter(button -> button == ButtonType.OK)
                .ifPresent(button -> {
                    accessRepository.deleteById(selected.getId());
                    reload(null);
                });
    }

    @FXML
    private void onTestConnection() {
        BankAccess selected = accessTable.getSelectionModel().getSelectedItem();
        if (selected == null) {
            return;
        }
        dialogs.askPin(window(), selected).ifPresent(pin -> runConnectionTest(selected, pin));
    }

    private void runConnectionTest(BankAccess access, char[] pin) {
        BankConnector.BankLogin login =
                new BankConnector.BankLogin(access.getBankCode(), access.getUserId(), pin);
        String fintsUrl = access.getFintsUrl();

        Task<Integer> task = new Task<>() {
            @Override
            protected Integer call() {
                try {
                    return connector.testConnection(login, fintsUrl);
                } finally {
                    Arrays.fill(pin, '\0');
                }
            }
        };
        task.setOnSucceeded(e -> {
            testRunning.set(false);
            int accounts = task.getValue();
            showAlert(Alert.AlertType.INFORMATION, "Verbindung erfolgreich",
                    "Die Verbindung zu „" + access.getName() + "“ wurde hergestellt. "
                            + (accounts == 1 ? "Es wurde 1 Konto gefunden."
                            : accounts + " Konten gefunden."));
        });
        task.setOnFailed(e -> {
            testRunning.set(false);
            Throwable error = task.getException();
            if (error instanceof UserCancelledException) {
                return; // Der Benutzer hat selbst abgebrochen, keine Fehlermeldung nötig.
            }
            showAlert(Alert.AlertType.ERROR, "Verbindung fehlgeschlagen",
                    error != null && error.getMessage() != null ? error.getMessage() : "Unbekannter Fehler.");
        });

        testRunning.set(true);
        Thread thread = new Thread(task, "bank-connection-test");
        thread.setDaemon(true);
        thread.start();
    }

    // ---- Hilfsmethoden --------------------------------------------------------------------

    /** Lädt alle Zugänge neu und wählt den mit der angegebenen ID aus (falls vorhanden). */
    private void reload(Long selectId) {
        items.setAll(accessRepository.findAll());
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
    }

    private void showAlert(Alert.AlertType type, String header, String message) {
        Alert alert = new Alert(type, message, ButtonType.OK);
        alert.initOwner(window());
        alert.setTitle("BankDesk");
        alert.setHeaderText(header);
        alert.showAndWait();
    }

    private Window window() {
        return accessTable.getScene().getWindow();
    }
}
