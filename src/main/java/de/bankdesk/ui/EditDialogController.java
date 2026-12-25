package de.bankdesk.ui;

import de.bankdesk.domain.AccessType;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.Psd2PsuType;
import de.bankdesk.service.BankAccessForm;
import de.bankdesk.service.BankAccessService;
import de.bankdesk.service.BankDirectory;
import de.bankdesk.service.BankDirectoryEntry;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.ComboBox;
import javafx.scene.control.Label;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.input.DragEvent;
import javafx.scene.input.TransferMode;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.io.File;
import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.CharBuffer;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/**
 * Controller für {@code fxml/edit-dialog.fxml}: Bank-Zugang anlegen oder bearbeiten. Liefert die
 * Eingaben als {@link BankAccessForm}; geprüft wird im {@link BankAccessService}, gespeichert
 * vom Aufrufer. Die angezeigte Entität wird nicht verändert.
 *
 * <p>Zur eingegebenen BLZ (oder einer eingefügten deutschen IBAN) werden Bankname und FinTS-URL aus
 * der {@link BankDirectory} vorgeschlagen. Eigene Eingaben werden nie überschrieben, nur zuvor
 * automatisch vorgeschlagene Werte.
 *
 * <p>PSD2-Zugänge (Enable Banking): Application-ID, privater Schlüssel (.pem, per Dateiauswahl oder Drag &amp; Drop;
 * bleibt bis zum Speichern als {@code char[]} im Speicher und wird bei Abbruch überschrieben), Bank und
 * Redirect-URL. Die Zugangsart lässt sich nur beim Anlegen wählen.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class EditDialogController {

    /** Größer ist keine PEM-Datei mit einem RSA-Schlüssel. */
    private static final long MAX_KEY_FILE = 64 * 1024;

    private final BankAccessService service;
    private final BankDirectory directory;
    private final BankTaskRunner runner;

    @FXML private Label titleLabel;
    @FXML private TextField nameField;
    @FXML private TextField bankCodeField;
    @FXML private Label bankHint;
    @FXML private TextField userIdField;
    @FXML private TextField fintsUrlField;
    @FXML private Label errorLabel;
    @FXML private Button saveButton;

    @FXML private VBox typeBox;
    @FXML private RadioButton fintsRadio;
    @FXML private RadioButton psd2Radio;
    @FXML private RadioButton amazonRadio;
    @FXML private Label amazonHint;
    @FXML private VBox fintsBox;
    @FXML private VBox psd2Box;
    @FXML private TextField applicationIdField;
    @FXML private VBox keyBox;
    @FXML private Label keyStatus;
    @FXML private ComboBox<Psd2Country> countryBox;
    @FXML private ComboBox<Psd2PsuType> psuTypeBox;
    @FXML private ComboBox<String> aspspBox;
    @FXML private Button loadBanksButton;
    @FXML private TextField redirectUrlField;

    private BankAccess existing;
    /** Geladener Schlüssel oder {@code null} (bei einem bestehenden Zugang: gespeicherten behalten). */
    private char[] privateKey;
    private BankAccessForm result;
    /** Zuletzt geladene Banken mit ihren Kontoarten, für die Vorbelegung der Kontoart. */
    private final Map<String, Set<Psd2PsuType>> loadedBanks = new HashMap<>();
    /** Zuletzt automatisch eingetragene Werte; nur diese dürfen bei einer anderen BLZ ersetzt werden. */
    private String suggestedName;
    private String suggestedUrl;

    public EditDialogController(BankAccessService service, BankDirectory directory, BankTaskRunner runner) {
        this.service = service;
        this.directory = directory;
        this.runner = runner;
    }

    @FXML
    private void initialize() {
        bankCodeField.textProperty().addListener((obs, oldText, text) -> onBankCodeChanged(text));
        psd2Radio.selectedProperty().addListener((obs, old, psd2) -> showType());
        amazonRadio.selectedProperty().addListener((obs, old, amazon) -> showType());
        redirectUrlField.setText(BankAccessForm.DEFAULT_REDIRECT_URL);
        countryBox.getItems().setAll(Psd2Country.all());
        countryBox.getSelectionModel().select(Psd2Country.of(BankAccessService.DEFAULT_COUNTRY));
        // Die Bankliste gilt für ein Land; nach einem Wechsel neu laden.
        countryBox.valueProperty().addListener((obs, old, country) -> {
            if (old != null && !old.equals(country)) {
                aspspBox.getItems().clear();
                loadedBanks.clear();
            }
        });
        psuTypeBox.getItems().setAll(Psd2PsuType.values());
        psuTypeBox.getSelectionModel().select(Psd2PsuType.PERSONAL);
        aspspBox.valueProperty().addListener((obs, old, bank) -> preselectPsuType(bank));
        keyStatus.setText("Kein Schlüssel geladen.");
        keyBox.setOnDragOver(this::onKeyDragOver);
        keyBox.setOnDragDropped(this::onKeyDropped);
        loadBanksButton.disableProperty().bind(runner.runningProperty());
        // PSD2 speichert über den Runner (Schlüsselbund); während eines Bankaufrufs würde er ablehnen.
        saveButton.disableProperty().bind(runner.runningProperty().and(psd2Radio.selectedProperty()));
    }

    private void showType() {
        boolean psd2 = psd2Radio.isSelected();
        boolean amazon = amazonRadio.isSelected();
        show(fintsBox, !psd2 && !amazon);
        show(psd2Box, psd2);
        show(amazonHint, amazon);
    }

    private static void show(javafx.scene.Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    /** Wird vom {@link DialogService} nach dem Laden der FXML-Datei aufgerufen. */
    void init(BankAccess existing) {
        this.existing = existing;
        if (existing == null) {
            titleLabel.setText("Neuer Bank-Zugang");
        } else if (existing.isPsd2()) {
            titleLabel.setText("Bank-Zugang bearbeiten");
            typeBox.setVisible(false);
            typeBox.setManaged(false);
            psd2Radio.setSelected(true);
            nameField.setText(existing.getName());
            applicationIdField.setText(existing.getPsd2ApplicationId());
            countryBox.getSelectionModel().select(Psd2Country.of(existing.getPsd2AspspCountry() == null
                    ? BankAccessService.DEFAULT_COUNTRY : existing.getPsd2AspspCountry()));
            psuTypeBox.getSelectionModel().select(existing.getPsd2PsuType() == null ? Psd2PsuType.BUSINESS
                    : existing.getPsd2PsuType());
            aspspBox.getEditor().setText(existing.getPsd2AspspName());
            redirectUrlField.setText(existing.getPsd2RedirectUrl());
            keyStatus.setText("Im Schlüsselbund gespeichert. Erneut laden bei einem neuen Schlüssel oder wenn BankDesk "
                    + "ihn im Schlüsselbund nicht findet.");
        } else if (existing.isAmazon()) {
            titleLabel.setText("Bank-Zugang bearbeiten");
            typeBox.setVisible(false);
            typeBox.setManaged(false);
            amazonRadio.setSelected(true);
            nameField.setText(existing.getName());
        } else {
            titleLabel.setText("Bank-Zugang bearbeiten");
            typeBox.setVisible(false);
            typeBox.setManaged(false);
            nameField.setText(existing.getName());
            userIdField.setText(existing.getUserId());
            fintsUrlField.setText(existing.getFintsUrl());
            // Zuletzt, damit der Vorschlag die vorhandenen Werte sieht und nur einen Hinweis zeigt.
            bankCodeField.setText(existing.getFormattedBankCode());
        }
    }

    Optional<BankAccessForm> getResult() {
        return Optional.ofNullable(result);
    }

    /** Nach dem Schließen (auch über das Fenster-X): einen nicht übernommenen Schlüssel überschreiben. */
    void discardKey() {
        wipeKey();
    }

    @FXML
    private void onSave() {
        BankAccessForm form = amazonRadio.isSelected() ? BankAccessForm.amazon(nameField.getText())
                : psd2Radio.isSelected()
                ? BankAccessForm.psd2(nameField.getText(), applicationIdField.getText(), redirectUrlField.getText(),
                        countryBox.getValue() == null ? null : countryBox.getValue().code(),
                        aspspBox.getEditor().getText(), psuTypeBox.getValue(), privateKey)
                : new BankAccessForm(nameField.getText(), bankCodeField.getText(),
                        userIdField.getText(), fintsUrlField.getText());
        List<String> errors = service.validate(existing == null ? null : existing.getId(), form);
        if (!errors.isEmpty()) {
            showError(String.join("\n", errors));
            return;
        }
        if (!form.isPsd2()) {
            wipeKey();
        }
        // Den Schlüssel übernimmt das Formular; überschrieben wird er nach dem Speichern.
        privateKey = null;
        result = form;
        close();
    }

    @FXML
    private void onCancel() {
        wipeKey();
        close();
    }

    // ---- PSD2 -------------------------------------------------------------------------------

    @FXML
    private void onLoadKey() {
        FileChooser chooser = new FileChooser();
        chooser.setTitle("Privaten Schlüssel laden");
        chooser.getExtensionFilters().addAll(new FileChooser.ExtensionFilter("PEM-Schlüssel", "*.pem"),
                new FileChooser.ExtensionFilter("Alle Dateien", "*.*"));
        File file = chooser.showOpenDialog(nameField.getScene().getWindow());
        if (file != null) {
            loadKey(file);
        }
    }

    private void onKeyDragOver(DragEvent event) {
        if (event.getDragboard().hasFiles()) {
            event.acceptTransferModes(TransferMode.COPY);
        }
        event.consume();
    }

    private void onKeyDropped(DragEvent event) {
        boolean done = false;
        if (event.getDragboard().hasFiles() && !event.getDragboard().getFiles().isEmpty()) {
            loadKey(event.getDragboard().getFiles().getFirst());
            done = true;
        }
        event.setDropCompleted(done);
        event.consume();
    }

    /** Liest die Datei als {@code char[]}; die Bytes werden danach überschrieben. Der Inhalt wird nie angezeigt. */
    private void loadKey(File file) {
        try {
            if (Files.size(file.toPath()) > MAX_KEY_FILE) {
                showError("Die Datei ist zu groß für einen Schlüssel.");
                return;
            }
            byte[] bytes = Files.readAllBytes(file.toPath());
            CharBuffer chars = StandardCharsets.UTF_8.decode(ByteBuffer.wrap(bytes));
            Arrays.fill(bytes, (byte) 0);
            char[] key = new char[chars.remaining()];
            chars.get(key);
            Arrays.fill(chars.array(), '\0');
            wipeKey();
            privateKey = key;
            keyStatus.setText("Geladen: " + file.getName());
            hideError();
        } catch (IOException e) {
            showError("Die Datei ließ sich nicht lesen.");
        }
    }

    /** Fragt die Banken bei Enable Banking ab (Hintergrund, mit Application-ID und Schlüssel). */
    @FXML
    private void onLoadBanks() {
        String applicationId = applicationIdField.getText();
        if (privateKey == null && (existing == null || !existing.isPsd2()
                || !trim(applicationId).equals(existing.getPsd2ApplicationId()))) {
            showError("Bitte zuerst Application-ID und privaten Schlüssel eingeben.");
            return;
        }
        hideError();
        String typed = aspspBox.getEditor().getText();
        // Eigene Kopie: der Dialog kann seinen Schlüssel überschreiben, bevor die Abfrage startet.
        char[] key = privateKey == null ? null : privateKey.clone();
        String country = countryBox.getValue() == null ? null : countryBox.getValue().code();
        runner.run(nameField.getScene().getWindow(), "Bankenliste von Enable Banking wird geladen …",
                () -> {
                    try {
                        return service.psd2Banks(applicationId, key, country);
                    } finally {
                        if (key != null) {
                            Arrays.fill(key, '\0');
                        }
                    }
                },
                banks -> {
                    loadedBanks.clear();
                    banks.forEach(bank -> loadedBanks.put(bank.name(), bank.psuTypes()));
                    aspspBox.getItems().setAll(banks.stream().map(BankAccessService.Psd2Bank::name).toList());
                    aspspBox.getEditor().setText(typed);
                    aspspBox.show();
                });
    }

    /** Bietet die gewählte Bank nur eine Kontoart an, wird sie vorbelegt. */
    private void preselectPsuType(String bank) {
        Set<Psd2PsuType> types = bank == null ? null : loadedBanks.get(bank);
        if (types != null && types.size() == 1) {
            psuTypeBox.getSelectionModel().select(types.iterator().next());
        }
    }

    private void wipeKey() {
        if (privateKey != null) {
            Arrays.fill(privateKey, '\0');
            privateKey = null;
        }
    }

    // ---- Vorschlag aus der Bankliste ------------------------------------------------------

    private void onBankCodeChanged(String text) {
        var bankCodeFromIban = BankDirectory.bankCodeFromIban(text);
        if (bankCodeFromIban.isPresent()) {
            // Nicht im Listener des Feldes selbst ändern; der neue Text löst den Vorschlag erneut aus.
            String bankCode = BankAccess.formatBankCode(bankCodeFromIban.get());
            Platform.runLater(() -> bankCodeField.setText(bankCode));
            return;
        }
        String digits = text == null ? "" : text.replaceAll("\\s", "");
        if (!digits.matches("\\d{8}")) {
            showBankHint(null);
            return;
        }
        directory.findByBankCode(digits).ifPresentOrElse(this::suggest,
                () -> showBankHint("BLZ nicht in der Bankliste."));
    }

    private void suggest(BankDirectoryEntry bank) {
        String name = trim(nameField.getText());
        if (bank.name() != null && (name.isEmpty() || name.equals(suggestedName))) {
            nameField.setText(bank.name());
            suggestedName = bank.name();
        }

        String description = describe(bank);
        if (bank.fintsUrl() == null) {
            showBankHint(description + "\nFür diese Bank ist keine FinTS-URL bekannt – bitte von der Webseite "
                    + "der Bank eintragen.");
            return;
        }
        String url = trim(fintsUrlField.getText());
        if (url.isEmpty() || url.equals(suggestedUrl)) {
            fintsUrlField.setText(bank.fintsUrl());
            suggestedUrl = bank.fintsUrl();
            showBankHint(description);
        } else if (!url.equals(bank.fintsUrl())) {
            showBankHint(description + "\nLaut Bankliste: " + bank.fintsUrl());
        } else {
            showBankHint(description);
        }
    }

    private static String describe(BankDirectoryEntry bank) {
        StringBuilder text = new StringBuilder(bank.name() == null ? "Bank gefunden" : bank.name());
        if (bank.location() != null) {
            text.append(", ").append(bank.location());
        }
        if (bank.bic() != null) {
            text.append(" · BIC ").append(bank.bic());
        }
        return text.toString();
    }

    private void showBankHint(String text) {
        boolean visible = text != null;
        bankHint.setText(visible ? text : "");
        bankHint.setVisible(visible);
        bankHint.setManaged(visible);
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }

    private void showError(String message) {
        errorLabel.setText(message);
        errorLabel.setVisible(true);
        errorLabel.setManaged(true);
    }

    private void hideError() {
        errorLabel.setVisible(false);
        errorLabel.setManaged(false);
    }

    private void close() {
        ((Stage) nameField.getScene().getWindow()).close();
    }
}
