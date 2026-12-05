package de.bankdesk.ui;

import de.bankdesk.domain.BankAccess;
import de.bankdesk.service.BankAccessService;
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

import java.util.function.LongConsumer;

/**
 * Controller für {@code fxml/bankaccess.fxml} (Bereich "Bank-Zugänge"): Zugänge verwalten. Ein Doppelklick
 * auf einen Zugang öffnet dessen Konten im Bereich "Konten" ({@link AccountsController}). Wird von Spring erzeugt
 * (siehe {@code FxApplication}), daher funktioniert Konstruktor-Injection. Enthält keine Fachlogik.
 */
@Component
public class BankAccessController {

    private final BankAccessService accessService;
    private final BankActions actions;
    private final DialogService dialogs;

    private final ObservableList<BankAccess> items = FXCollections.observableArrayList();

    private LongConsumer onOpenAccess = id -> { };
    private Runnable onDataChanged = () -> { };

    @FXML private Button editButton;
    @FXML private Button deleteButton;
    @FXML private Button resetButton;
    @FXML private Button forgetPinButton;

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

    public BankAccessController(BankAccessService accessService, BankActions actions, DialogService dialogs) {
        this.accessService = accessService;
        this.actions = actions;
        this.dialogs = dialogs;
    }

    /** Doppelklick auf einen Zugang: öffnet dessen Konten im Bereich "Konten". */
    void setOnOpenAccess(LongConsumer onOpenAccess) {
        this.onOpenAccess = onOpenAccess;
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

        accessTable.setRowFactory(t -> {
            TableRow<BankAccess> row = new TableRow<>();
            row.setOnMouseClicked(e -> {
                if (e.getClickCount() == 2 && !row.isEmpty()) {
                    onOpenAccess.accept(row.getItem().getId());
                }
            });
            return row;
        });

        var noSelection = accessTable.getSelectionModel().selectedItemProperty().isNull();
        var busy = actions.runningProperty();
        editButton.disableProperty().bind(noSelection);
        deleteButton.disableProperty().bind(noSelection.or(busy));
        // Nicht während eines Bankaufrufs: die Passport-Datei ist dann in Benutzung.
        resetButton.disableProperty().bind(noSelection.or(busy));
        forgetPinButton.disableProperty().bind(noSelection);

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
    private void onResetLocalData() {
        BankAccess selected = selectedAccess();
        if (selected == null) {
            return;
        }
        boolean confirmed = dialogs.confirm(window(), "Lokale Daten zurücksetzen", "Lokale Bankdaten zurücksetzen?",
                "Die lokal gespeicherten Bankdaten von „" + selected.getName() + "“ (Passport-Datei mit "
                        + "Bankparametern und TAN-Verfahren) werden gelöscht und beim nächsten Abruf neu angelegt. "
                        + "Das ist nötig, wenn sie sich nach einer PIN-Änderung nicht mehr öffnen lassen. "
                        + "Konten, Umsätze und das Überweisungsprotokoll bleiben erhalten.");
        if (confirmed) {
            accessService.resetLocalData(selected.getId());
        }
    }

    @FXML
    private void onForgetPin() {
        BankAccess selected = selectedAccess();
        if (selected != null) {
            actions.forgetPin(selected);
        }
    }

    // ---- Hilfsmethoden --------------------------------------------------------------------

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
    }

    private BankAccess selectedAccess() {
        return accessTable.getSelectionModel().getSelectedItem();
    }

    private Window window() {
        return accessTable.getScene().getWindow();
    }
}
