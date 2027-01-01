package de.bankdesk.ui;

import de.bankdesk.service.AppRestart;
import de.bankdesk.service.backup.BackupException;
import de.bankdesk.service.backup.BackupPreview;
import de.bankdesk.service.backup.BackupResult;
import de.bankdesk.service.backup.BackupService;
import javafx.application.Platform;
import javafx.fxml.FXML;
import javafx.scene.Node;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Label;
import javafx.scene.control.PasswordField;
import javafx.scene.control.RadioButton;
import javafx.scene.control.TextField;
import javafx.scene.control.ToggleButton;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.FileChooser;
import javafx.stage.Stage;
import org.kordamp.ikonli.javafx.FontIcon;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.io.File;
import java.nio.file.Files;
import java.nio.file.InvalidPathException;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.Optional;
import java.util.concurrent.Callable;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;

/**
 * Controller für {@code fxml/backup-dialog.fxml}. Sichern: Datei, Verschlüsselung, Passwort mit Wiederholung.
 * Wiederherstellen in zwei Schritten: erst prüfen und zeigen, was in der Sicherung steckt, dann nach einer Rückfrage
 * alle Daten ersetzen und BankDesk neu starten. Läuft über den {@link BankTaskRunner}, damit nie gleichzeitig ein
 * Bankabruf schreibt; solange etwas läuft, lässt sich der Dialog nicht schließen.
 */
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class BackupDialogController {

    private static final int MIN_LENGTH = 8;
    private static final DateTimeFormatter TIME = DateTimeFormatter.ofPattern("dd.MM.yyyy 'um' HH:mm 'Uhr'");
    private static final String CREATE_HINT = "Gesichert werden Zugänge, Konten, Umsätze, Regeln, Kontenpläne, Aufträge, "
            + "Depots und Kontoauszüge. Nicht enthalten: PINs, PSD2-Schlüssel (.pem) und das Masterpasswort.";
    private static final String RESTORE_HINT = "Die Sicherung ersetzt alle Daten in BankDesk. Danach startet BankDesk neu. "
            + "Auf einem neuen Rechner fragt es die PINs neu ab; für PSD2-Zugänge die .pem-Datei erneut laden.";

    private final BackupService service;
    private final BankTaskRunner runner;
    private final DialogService dialogs;
    /** Startet BankDesk sich selbst neu oder beendet es sich nur? In Tests ersetzt. */
    private final BooleanSupplier restarts;
    private final Runnable restart;

    @FXML private HBox modeBox;
    @FXML private RadioButton createRadio;
    @FXML private RadioButton restoreRadio;
    @FXML private TextField fileField;
    @FXML private Button browseButton;
    @FXML private CheckBox encryptBox;
    @FXML private Label plainWarning;
    @FXML private VBox passwordBox;
    @FXML private PasswordField passwordField;
    @FXML private TextField passwordVisibleField;
    @FXML private ToggleButton showPasswordToggle;
    @FXML private FontIcon showPasswordIcon;
    @FXML private VBox repeatBox;
    @FXML private PasswordField repeatField;
    @FXML private TextField repeatVisibleField;
    @FXML private VBox previewBox;
    @FXML private Label previewLabel;
    @FXML private Label previewDetails;
    @FXML private Label scopeHint;
    @FXML private HBox busyBox;
    @FXML private Label busyLabel;
    @FXML private Label errorLabel;
    @FXML private Button cancelButton;
    @FXML private Button actionButton;
    @FXML private FontIcon actionIcon;

    /** Geprüfte Sicherung; {@code null} = noch nicht geprüft oder seitdem geändert. */
    private BackupPreview preview;
    /** Im Dateidialog bestätigtes Ziel: Der hat schon gefragt, ob die Datei ersetzt werden soll. */
    private Path confirmedTarget;
    private BackupResult result;

    @Autowired
    public BackupDialogController(BackupService service, BankTaskRunner runner, DialogService dialogs,
                                  ObjectProvider<Restarter> restarter) {
        this(service, runner, dialogs, AppRestart::available,
                () -> restarter.getIfAvailable(() -> Platform::exit).restart());
    }

    BackupDialogController(BackupService service, BankTaskRunner runner, DialogService dialogs, BooleanSupplier restarts,
                           Runnable restart) {
        this.service = service;
        this.runner = runner;
        this.dialogs = dialogs;
        this.restarts = restarts;
        this.restart = restart;
    }

    @FXML
    private void initialize() {
        passwordVisibleField.textProperty().bindBidirectional(passwordField.textProperty());
        repeatVisibleField.textProperty().bindBidirectional(repeatField.textProperty());
        showPasswordToggle.selectedProperty().addListener((obs, was, show) -> showPassword(show));
        restoreRadio.selectedProperty().addListener((obs, was, restore) -> {
            clearPasswords();
            fileField.setText(restore ? "" : service.defaultTarget(encryptBox.isSelected()).toString());
            refresh();
        });
        encryptBox.selectedProperty().addListener((obs, was, encrypt) -> {
            adaptExtension(encrypt);
            refresh();
        });
        fileField.textProperty().addListener((obs, was, text) -> refresh());
        passwordField.textProperty().addListener((obs, was, text) -> refresh());
        fileField.setText(service.defaultTarget(true).toString());
        refresh();
    }

    /** Fertige Sicherung; leer = abgebrochen. */
    Optional<BackupResult> getResult() {
        return Optional.ofNullable(result);
    }

    /** Zeigt die Felder des gewählten Schritts; jede Änderung verwirft die Vorschau. */
    private void refresh() {
        boolean restore = restoreRadio.isSelected();
        preview = null;
        show(previewBox, false);
        show(errorLabel, false);
        show(encryptBox, !restore);
        show(plainWarning, !restore && !encryptBox.isSelected());
        show(repeatBox, !restore);
        show(passwordBox, restore ? encryptedFile() : encryptBox.isSelected());
        scopeHint.setText(restore ? RESTORE_HINT : CREATE_HINT);
        action(restore ? "Sicherung prüfen" : "Sichern", restore ? "fas-search" : "fas-save");
    }

    private void action(String text, String icon) {
        actionButton.setText(text);
        actionIcon.setIconLiteral(icon);
    }

    private boolean encryptedFile() {
        Path file = file();
        if (file == null || !Files.isRegularFile(file)) {
            return false;
        }
        try {
            return service.needsPassword(file);
        } catch (BackupException e) {
            return false; // meldet das Prüfen
        }
    }

    @FXML
    private void onBrowse() {
        FileChooser chooser = new FileChooser();
        chooser.getExtensionFilters().addAll(
                new FileChooser.ExtensionFilter("BankDesk-Sicherung", "*.zip.enc", "*.zip"),
                new FileChooser.ExtensionFilter("Alle Dateien", "*.*"));
        Path current = file();
        Path folder = current == null || current.getParent() == null ? service.defaultTarget(true).getParent()
                : current.getParent();
        if (folder != null && Files.isDirectory(folder)) {
            chooser.setInitialDirectory(folder.toFile());
        }
        File chosen;
        if (restoreRadio.isSelected()) {
            chooser.setTitle("Sicherung auswählen");
            chosen = chooser.showOpenDialog(window());
        } else {
            chooser.setTitle("Sichern unter");
            if (current != null && current.getFileName() != null) {
                chooser.setInitialFileName(current.getFileName().toString());
            }
            chosen = chooser.showSaveDialog(window());
        }
        if (chosen != null) {
            confirmedTarget = chosen.toPath();
            fileField.setText(chosen.getPath());
        }
    }

    @FXML
    private void onAction() {
        Path file = file();
        if (file == null) {
            showError("Bitte eine Datei angeben.");
        } else if (runner.isRunning()) {
            showError("Es läuft gerade ein Bankabruf. Bitte warten, bis er fertig ist.");
        } else if (createRadio.isSelected()) {
            create(file);
        } else if (preview == null) {
            inspect(file);
        } else {
            restore(file);
        }
    }

    private void create(Path file) {
        boolean encrypt = encryptBox.isSelected();
        if (encrypt) {
            if (passwordField.getText().length() < MIN_LENGTH) {
                showError("Das Sicherungspasswort muss mindestens " + MIN_LENGTH + " Zeichen lang sein.");
                return;
            }
            if (!passwordField.getText().equals(repeatField.getText())) {
                showError("Die beiden Eingaben stimmen nicht überein.");
                return;
            }
        }
        if (Files.isDirectory(file)) {
            showError("Bitte eine Datei angeben, keinen Ordner.");
            return;
        }
        if (Files.exists(file) && !file.equals(confirmedTarget) && !dialogs.confirm(window(), "Datensicherung",
                "Datei überschreiben?", "Die Datei " + file + " gibt es schon. Ersetzen?")) {
            return;
        }
        char[] password = encrypt ? passwordField.getText().toCharArray() : null;
        run("Datensicherung wird erstellt und geprüft …", () -> service.create(file, password), created -> {
            result = created;
            clearPasswords();
            window().close();
        });
    }

    private void inspect(Path file) {
        if (!Files.isRegularFile(file)) {
            showError("Die Datei gibt es nicht.");
            return;
        }
        char[] password = password();
        run("Sicherung wird geprüft …", () -> service.inspect(file, password), found -> {
            preview = found;
            previewLabel.setText("Sicherung vom " + found.createdAt().format(TIME) + " (BankDesk " + found.appVersion() + ")");
            previewDetails.setText("Zugänge: " + found.accesses() + " · Konten: " + found.accounts() + " · Umsätze: "
                    + found.bookings() + " · Kontoauszüge: " + found.statements());
            show(previewBox, true);
            action("Wiederherstellen …", "fas-undo");
        });
    }

    private void restore(Path file) {
        if (!dialogs.confirmCarefully(window(), "Datensicherung", "Alle Daten ersetzen?",
                "Alle jetzigen Daten in BankDesk werden durch die Sicherung vom " + preview.createdAt().format(TIME)
                        + " ersetzt. Der bisherige Stand der Datenbank bleibt als verschlüsselte Kopie im Datenordner unter "
                        + "data/vor-wiederherstellung.", "Alle Daten ersetzen", "Abbrechen")) {
            return;
        }
        char[] password = password();
        run("Sicherung wird zurückgespielt …", () -> service.restore(file, password), restored -> {
            clearPasswords();
            // Kein Weiterarbeiten: Hibernate und die Bereiche kennen noch die alten Daten
            dialogs.showInfo(window(), "Datensicherung", "Die Sicherung ist zurückgespielt",
                    restarts.getAsBoolean() ? "BankDesk startet jetzt neu." : "BankDesk wird jetzt beendet. Bitte danach neu starten.");
            restart.run();
        });
    }

    private <T> void run(String description, Callable<T> work, Consumer<T> onSuccess) {
        Stage window = window();
        setBusy(description);
        window.setOnCloseRequest(event -> {
            if (busyBox.isVisible()) {
                event.consume();
            }
        });
        String[] error = {null};
        runner.run(window, description, work, value -> {
            setBusy(null);
            onSuccess.accept(value);
        }, failure -> {
            if (failure instanceof BackupException) {
                error[0] = failure.getMessage(); // im Dialog statt als eigener Fehlerdialog
                return true;
            }
            return false;
        }, () -> {
            setBusy(null);
            if (error[0] != null) {
                showError(error[0]);
            }
        });
    }

    /** @param description {@code null} = fertig */
    private void setBusy(String description) {
        boolean busy = description != null;
        for (Node node : new Node[]{modeBox, fileField, browseButton, encryptBox, passwordBox, cancelButton, actionButton}) {
            node.setDisable(busy);
        }
        busyLabel.setText(busy ? description : "");
        show(busyBox, busy);
        if (busy) {
            show(errorLabel, false);
        }
    }

    @FXML
    private void onCancel() {
        clearPasswords();
        window().close();
    }

    private char[] password() {
        return passwordBox.isVisible() ? passwordField.getText().toCharArray() : null;
    }

    private Path file() {
        String text = fileField.getText() == null ? "" : fileField.getText().strip();
        try {
            return text.isEmpty() ? null : Path.of(text).toAbsolutePath();
        } catch (InvalidPathException e) {
            return null;
        }
    }

    /** {@code .zip} und {@code .zip.enc} folgen dem Haken „verschlüsseln“. */
    private void adaptExtension(boolean encrypt) {
        String text = fileField.getText();
        if (encrypt && text.endsWith(".zip")) {
            fileField.setText(text + ".enc");
        } else if (!encrypt && text.endsWith(".zip.enc")) {
            fileField.setText(text.substring(0, text.length() - ".enc".length()));
        }
    }

    private void clearPasswords() {
        passwordField.clear();
        repeatField.clear();
    }

    private void showPassword(boolean show) {
        show(passwordField, !show);
        show(passwordVisibleField, show);
        show(repeatField, !show);
        show(repeatVisibleField, show);
        showPasswordIcon.setIconLiteral(show ? "fas-eye-slash" : "fas-eye");
        TextField active = show ? passwordVisibleField : passwordField;
        active.requestFocus();
        active.positionCaret(active.getText().length());
    }

    private void showError(String message) {
        errorLabel.setText(message);
        show(errorLabel, true);
    }

    private Stage window() {
        return (Stage) actionButton.getScene().getWindow();
    }

    private static void show(Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }
}
