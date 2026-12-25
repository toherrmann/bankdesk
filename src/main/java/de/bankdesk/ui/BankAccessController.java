package de.bankdesk.ui;

import de.bankdesk.domain.BankAccess;
import de.bankdesk.service.BankAccessForm;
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
    @FXML private Button renewConsentButton;

    @FXML private TableView<BankAccess> accessTable;
    @FXML private TableColumn<BankAccess, String> nameColumn;
    @FXML private TableColumn<BankAccess, String> typeColumn;
    @FXML private TableColumn<BankAccess, String> bankCodeColumn;
    @FXML private TableColumn<BankAccess, String> userIdColumn;

    @FXML private Label emptyHint;
    @FXML private VBox detailBox;
    @FXML private Label detailTitle;
    @FXML private Label detailSubtitle;
    @FXML private Label bankCodeLabel;
    @FXML private Label userIdLabel;
    @FXML private Label fintsUrlLabel;
    @FXML private Label detailInfo;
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
        typeColumn.setCellValueFactory(c -> new SimpleStringProperty(describeType(c.getValue())));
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
        var selectedPsd2 = javafx.beans.binding.Bindings.createBooleanBinding(
                () -> selectedAccess() != null && selectedAccess().isPsd2(),
                accessTable.getSelectionModel().selectedItemProperty());
        var selectedFints = javafx.beans.binding.Bindings.createBooleanBinding(
                () -> selectedAccess() != null && selectedAccess().isFints(),
                accessTable.getSelectionModel().selectedItemProperty());
        // Nicht während eines Bankaufrufs: die Passport-Datei ist dann in Benutzung. Amazon hat keine lokalen Daten.
        resetButton.disableProperty().bind(noSelection.or(busy).or(selectedFints.not().and(selectedPsd2.not())));
        forgetPinButton.disableProperty().bind(selectedFints.not());
        renewConsentButton.disableProperty().bind(selectedPsd2.not().or(busy));

        accessTable.getSelectionModel().selectedItemProperty()
                .addListener((obs, oldValue, selected) -> showDetails(selected));

        reload(null);
    }

    // ---- Aktionen -------------------------------------------------------------------------

    @FXML
    private void onNew() {
        dialogs.editAccess(window(), null).ifPresent(form -> save(null, form));
    }

    /** FinTS direkt, PSD2 im Hintergrund (Schlüsselbund); ein neuer PSD2-Zugang wird danach gleich abgerufen. */
    private void save(Long id, BankAccessForm form) {
        if (form.isPsd2()) {
            actions.savePsd2Access(window(), id, form, saved -> {
                reload(saved.getId());
                onDataChanged.run();
            }, () -> {
                reload(id != null ? id : selectedId());
                onDataChanged.run();
            });
            return;
        }
        BankAccess saved = accessService.save(id, form);
        reload(saved.getId());
        onDataChanged.run();
    }

    @FXML
    private void onRenewConsent() {
        BankAccess selected = selectedAccess();
        if (selected != null) {
            long id = selected.getId();
            actions.renewConsent(window(), selected, () -> reload(id));
        }
    }

    private Long selectedId() {
        BankAccess selected = selectedAccess();
        return selected == null ? null : selected.getId();
    }

    /** Spalte „Zugang“: FinTS, bei PSD2 mit Ablauf der Freigabe. */
    static String describeType(BankAccess access) {
        if (access.isAmazon()) {
            return "Amazon";
        }
        if (!access.isPsd2()) {
            return "FinTS/HBCI";
        }
        if (access.getPsd2SessionId() == null || access.getPsd2ValidUntil() == null
                || !access.getPsd2ValidUntil().isAfter(java.time.LocalDateTime.now())) {
            return "PSD2 · Freigabe nötig";
        }
        return "PSD2 · Freigabe bis " + access.getPsd2ValidUntil()
                .format(java.time.format.DateTimeFormatter.ofPattern("dd.MM.yyyy"));
    }

    @FXML
    private void onEdit() {
        BankAccess selected = selectedAccess();
        if (selected == null) {
            return;
        }
        dialogs.editAccess(window(), selected).ifPresent(form -> save(selected.getId(), form));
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
        String text = selected.isPsd2()
                ? "Die Freigabe von „" + selected.getName() + "“ wird verworfen und bei Enable Banking beendet. "
                        + "Beim nächsten Abruf holt BankDesk eine neue Freigabe im Browser ein. "
                        + "Konten und Umsätze bleiben erhalten."
                : "Die lokal gespeicherten Bankdaten von „" + selected.getName() + "“ (Passport-Datei mit "
                        + "Bankparametern und TAN-Verfahren) werden gelöscht und beim nächsten Abruf neu angelegt. "
                        + "Das ist nötig, wenn sie sich nach einer PIN-Änderung nicht mehr öffnen lassen. "
                        + "Konten, Umsätze und das Überweisungsprotokoll bleiben erhalten.";
        boolean confirmed = dialogs.confirm(window(), "Lokale Daten zurücksetzen", "Lokale Bankdaten zurücksetzen?",
                text);
        if (confirmed) {
            accessService.resetLocalData(selected.getId());
            reload(selected.getId());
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

        if (hasSelection && access.isPsd2()) {
            detailTitle.setText(access.getName());
            detailSubtitle.setText("Bank-Zugang · PSD2 über Enable Banking");
            nameField.setText(access.getName());
            bankCodeLabel.setText("Bank");
            bankCodeField.setText(access.getPsd2AspspName());
            userIdLabel.setText("Application-ID");
            userIdField.setText(access.getPsd2ApplicationId());
            fintsUrlLabel.setText("Freigabe");
            fintsUrlField.setText(describeType(access).substring("PSD2 · ".length()));
            detailInfo.setText("Der private Schlüssel liegt im Schlüsselbund des Systems, nie in der Datenbank. "
                    + "Per PSD2 ruft BankDesk nur ab; die Freigabe erneuerst du mit „Freigabe erneuern …“.");
        } else if (hasSelection && access.isAmazon()) {
            detailTitle.setText(access.getName());
            detailSubtitle.setText("Amazon-Bestellungen · amazon.de");
            nameField.setText(access.getName());
            bankCodeLabel.setText("Anbieter");
            bankCodeField.setText("amazon.de");
            userIdLabel.setText("Anmeldung");
            userIdField.setText("im Browserfenster beim Abruf");
            fintsUrlLabel.setText("Gespeichert");
            fintsUrlField.setText("nichts (kein Passwort, Anmeldung bis Programmende)");
            detailInfo.setText("BankDesk liest beim Abruf die Seiten „Ihre Zahlungen“ und „Meine Bestellungen“ in "
                    + "einem eigenen Browserfenster, in dem du dich selbst anmeldest.");
        } else if (hasSelection) {
            detailTitle.setText(access.getName());
            detailSubtitle.setText("Bank-Zugang · FinTS/HBCI");
            nameField.setText(access.getName());
            bankCodeLabel.setText("BLZ");
            bankCodeField.setText(access.getFormattedBankCode());
            userIdLabel.setText("Benutzerkennung");
            userIdField.setText(access.getUserId());
            fintsUrlLabel.setText("FinTS-URL");
            fintsUrlField.setText(access.getFintsUrl());
            detailInfo.setText("Die PIN wird nach der ersten korrekten Eingabe im Schlüsselbund des Systems "
                    + "gespeichert (abwählbar im PIN-Dialog), nie in der Datenbank. Die TAN wird nie gespeichert.");
        }
    }

    private BankAccess selectedAccess() {
        return accessTable.getSelectionModel().getSelectedItem();
    }

    private Window window() {
        return accessTable.getScene().getWindow();
    }
}
