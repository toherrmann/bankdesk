package de.bankdesk.ui;

import de.bankdesk.service.AboutInfo;
import de.bankdesk.service.AboutService;
import de.bankdesk.service.AppSettings;
import de.bankdesk.service.update.InstallKind;
import de.bankdesk.service.update.UpdateCheck;
import de.bankdesk.service.update.UpdateService;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.fxml.FXML;
import javafx.scene.control.Button;
import javafx.scene.control.CheckBox;
import javafx.scene.control.Hyperlink;
import javafx.scene.control.Label;
import javafx.scene.control.ProgressBar;
import javafx.scene.control.ProgressIndicator;
import javafx.scene.control.TextArea;
import javafx.scene.input.Clipboard;
import javafx.scene.input.ClipboardContent;
import javafx.scene.layout.HBox;
import javafx.scene.layout.VBox;
import javafx.stage.Stage;
import javafx.stage.Window;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.ConfigurableBeanFactory;
import org.springframework.context.annotation.Scope;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.nio.file.Path;
import java.time.format.DateTimeFormatter;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;

/**
 * Controller für {@code fxml/about-dialog.fxml}: „Über BankDesk“ mit Version, Systemangaben, Lizenz und Links,
 * Updates (Feature 34) und Unterstützung per PayPal (QR-Code und Link). Links öffnet der Standard-Browser über
 * {@link BrowserOpener}. Prüfung und Download laufen als {@link Task} auf eigenen Threads, nicht über den
 * {@link BankTaskRunner} (kein Bankaufruf); installiert wird nur, solange kein Bankaufruf läuft.
 */
@Slf4j
@Component
@Scope(ConfigurableBeanFactory.SCOPE_PROTOTYPE)
public class AboutDialogController {

    private static final DateTimeFormatter DATE = DateTimeFormatter.ofPattern("dd.MM.yyyy");

    private final AboutService service;
    private final UpdateService updates;
    private final AppSettings settings;
    private final BankTaskRunner runner;
    private final DialogService dialogs;
    private final ObjectProvider<BrowserOpener> opener;
    private final StatusInfo statusInfo;
    private final ObjectProvider<Restarter> restarter;
    /** Beendet BankDesk regulär ({@code FxApplication.stop} schließt Spring und Datenbank); in Tests ersetzbar. */
    private Runnable exit = Platform::exit;

    @FXML private Label versionLabel;
    @FXML private Label modeLabel;
    @FXML private Label javaLabel;
    @FXML private Label javaFxLabel;
    @FXML private Label osLabel;
    @FXML private Hyperlink dataDirLink;
    @FXML private Button copyButton;
    @FXML private Button closeButton;

    @FXML private CheckBox checkOnStartBox;
    @FXML private Button checkButton;
    @FXML private ProgressIndicator checkProgress;
    @FXML private Label updateStatusLabel;
    @FXML private VBox updatePane;
    @FXML private TextArea notesArea;
    @FXML private Button installButton;
    @FXML private HBox downloadBox;
    @FXML private ProgressBar downloadProgress;
    @FXML private Label downloadLabel;

    private AboutInfo info;
    private UpdateCheck check;
    private Task<?> download;

    public AboutDialogController(AboutService service, UpdateService updates, AppSettings settings, BankTaskRunner runner,
                                 DialogService dialogs, ObjectProvider<BrowserOpener> opener, StatusInfo statusInfo,
                                 ObjectProvider<Restarter> restarter) {
        this.service = service;
        this.updates = updates;
        this.settings = settings;
        this.runner = runner;
        this.dialogs = dialogs;
        this.opener = opener;
        this.statusInfo = statusInfo;
        this.restarter = restarter;
    }

    void setExit(Runnable exit) {
        this.exit = exit;
    }

    @FXML
    private void initialize() {
        info = service.info();
        versionLabel.setText("Version " + info.version());
        modeLabel.setText(info.mode());
        javaLabel.setText(info.java());
        javaFxLabel.setText(info.javaFx());
        osLabel.setText(info.os());
        dataDirLink.setText(info.dataDir().toString());
        // Fokus auf „Schließen“ statt auf den ersten Link
        Platform.runLater(closeButton::requestFocus);

        checkOnStartBox.setSelected(settings.checkUpdatesOnStart());
        updates.lastCheck().ifPresentOrElse(this::showCheck, () -> updateStatusLabel.setText(
                updates.installKind() == InstallKind.NONE ? "Entwicklungsversion – Updates über git." : ""));
        // Ein Abbruch per Fensterschließen stoppt auch einen laufenden Download
        closeButton.sceneProperty().addListener((obs, old, scene) -> {
            if (scene != null) {
                scene.windowProperty().addListener((o, oldWindow, window) -> {
                    if (window != null) {
                        window.setOnHidden(event -> cancelDownload());
                    }
                });
            }
        });
    }

    // ---- Updates ------------------------------------------------------------------------

    @FXML
    private void onCheckOnStart() {
        settings.setCheckUpdatesOnStart(checkOnStartBox.isSelected());
    }

    @FXML
    private void onCheck() {
        Task<UpdateCheck> task = new Task<>() {
            @Override
            protected UpdateCheck call() throws Exception {
                return updates.check();
            }
        };
        checkButton.setDisable(true);
        setVisible(checkProgress, true);
        updateStatusLabel.setText("Suche nach Updates …");
        task.setOnSucceeded(event -> {
            checkDone();
            showCheck(task.getValue());
        });
        task.setOnFailed(event -> {
            checkDone();
            log.warn("Update-Prüfung fehlgeschlagen", task.getException());
            updateStatusLabel.setText("Prüfung fehlgeschlagen: " + message(task.getException()));
        });
        start(task, "update-check");
    }

    private void checkDone() {
        checkButton.setDisable(false);
        setVisible(checkProgress, false);
    }

    private void showCheck(UpdateCheck result) {
        check = result;
        String latest = result.release().version().toString();
        if (result.updateAvailable()) {
            String date = result.release().published() == null ? "" : " vom " + DATE.format(result.release().published());
            updateStatusLabel.setText("Version " + latest + date + " ist verfügbar (installiert: "
                    + result.current().orElseThrow() + ").");
            notesArea.setText(result.release().notes().isBlank() ? "Keine Angaben zu den Änderungen." : result.release().notes());
            installButton.setText(result.installable() ? "Update installieren" : "Download-Seite öffnen");
            setVisible(updatePane, true);
        } else {
            updateStatusLabel.setText(result.current().isPresent()
                    ? "BankDesk ist aktuell (neueste Version " + latest + ")."
                    : "Entwicklungsversion – neueste Version ist " + latest + ".");
            setVisible(updatePane, false);
        }
    }

    @FXML
    private void onReleasePage() {
        open(check == null ? URI.create(UpdateService.RELEASES_PAGE) : check.release().page());
    }

    @FXML
    private void onInstall() {
        if (check == null) {
            return;
        }
        if (!check.installable()) {
            onReleasePage();
            return;
        }
        if (runner.isRunning()) {
            updateStatusLabel.setText("Gerade läuft ein Bankabruf. Bitte installiere das Update danach.");
            return;
        }
        String version = check.release().version().toString();
        String message = switch (check.kind()) {
            case MSI -> "BankDesk lädt Version " + version + ", prüft sie und startet den Windows-Installer. "
                    + "BankDesk wird dabei beendet; starte es nach der Installation neu.";
            case DMG -> "BankDesk lädt Version " + version + ", prüft sie und öffnet das Disk-Image. "
                    + "BankDesk wird dabei beendet; ziehe BankDesk dann in den Ordner „Programme“ und ersetze die alte Version.";
            default -> "BankDesk lädt Version " + version + ", prüft sie und installiert sie. "
                    + "Dafür fragt das System nach deinem Passwort.";
        };
        if (!dialogs.ask(window(), "Update installieren", "Update auf Version " + version, message,
                "Update installieren", "Abbrechen")) {
            return;
        }
        startDownload();
    }

    private void startDownload() {
        UpdateCheck current = check;
        long size = current.asset().map(asset -> asset.size()).orElse(-1L);
        Task<Path> task = new Task<>() {
            @Override
            protected Path call() throws Exception {
                return updates.download(current, bytes -> {
                    updateProgress(bytes, size > 0 ? size : -1);
                    updateMessage(megabytes(bytes) + (size > 0 ? " von " + megabytes(size) : ""));
                }, this::isCancelled);
            }
        };
        download = task;
        downloadProgress.progressProperty().bind(task.progressProperty());
        downloadLabel.textProperty().bind(task.messageProperty());
        setVisible(downloadBox, true);
        installButton.setDisable(true);
        checkButton.setDisable(true);
        updateStatusLabel.setText("Lade Version " + current.release().version() + " …");
        task.setOnSucceeded(event -> {
            downloadDone();
            install(task.getValue());
        });
        task.setOnFailed(event -> {
            downloadDone();
            if (task.getException() instanceof CancellationException) {
                updateStatusLabel.setText("Download abgebrochen.");
            } else {
                log.warn("Update-Download fehlgeschlagen", task.getException());
                updateStatusLabel.setText("Download fehlgeschlagen: " + message(task.getException()));
            }
        });
        task.setOnCancelled(event -> {
            downloadDone();
            updateStatusLabel.setText("Download abgebrochen.");
        });
        start(task, "update-download");
    }

    private void downloadDone() {
        download = null;
        downloadProgress.progressProperty().unbind();
        downloadLabel.textProperty().unbind();
        setVisible(downloadBox, false);
        installButton.setDisable(false);
        checkButton.setDisable(false);
    }

    @FXML
    private void onCancelDownload() {
        cancelDownload();
    }

    private void cancelDownload() {
        if (download != null) {
            download.cancel();
        }
    }

    private void install(Path file) {
        List<String> command = updates.installCommand(file);
        if (!UpdateService.waitsForInstaller(command)) {
            try {
                updates.startInstaller(command);
            } catch (Exception e) {
                log.warn("Installer nicht gestartet", e);
                updateStatusLabel.setText("Installer nicht gestartet: " + message(e) + " Das Paket liegt unter " + file);
                return;
            }
            exit.run();
            return;
        }
        // Linux: pkexec fragt nach dem Passwort und installiert; danach Neustart anbieten
        Task<Integer> task = new Task<>() {
            @Override
            protected Integer call() throws Exception {
                return updates.runInstaller(command);
            }
        };
        installButton.setDisable(true);
        checkButton.setDisable(true);
        setVisible(checkProgress, true);
        updateStatusLabel.setText("Installiere … (das System fragt nach deinem Passwort)");
        task.setOnSucceeded(event -> {
            checkDone();
            installButton.setDisable(false);
            int exitCode = task.getValue();
            if (exitCode != 0) {
                updateStatusLabel.setText(exitCode == 126 || exitCode == 127
                        ? "Installation abgebrochen."
                        : "Installation fehlgeschlagen (Code " + exitCode + "), Protokoll unter " + file.resolveSibling("install.log"));
                return;
            }
            updateStatusLabel.setText("Version " + check.release().version() + " ist installiert.");
            setVisible(updatePane, false);
            if (dialogs.ask(window(), "Update installiert", "Version " + check.release().version() + " ist installiert",
                    "Die neue Version gilt nach einem Neustart von BankDesk.", "Jetzt neu starten", "Später")) {
                restarter.getIfAvailable(() -> () -> exit.run()).restart();
            }
        });
        task.setOnFailed(event -> {
            checkDone();
            installButton.setDisable(false);
            log.warn("Installation fehlgeschlagen", task.getException());
            updateStatusLabel.setText("Installation fehlgeschlagen: " + message(task.getException()));
        });
        start(task, "update-install");
    }

    private static String megabytes(long bytes) {
        return String.format(Locale.GERMANY, "%.1f MB", bytes / 1_000_000.0);
    }

    private static String message(Throwable error) {
        return error.getMessage() == null ? error.getClass().getSimpleName() : error.getMessage();
    }

    private static void start(Task<?> task, String name) {
        Thread thread = new Thread(task, name);
        thread.setDaemon(true);
        thread.start();
    }

    private static void setVisible(javafx.scene.Node node, boolean visible) {
        node.setVisible(visible);
        node.setManaged(visible);
    }

    // ---- Links und Systemangaben -----------------------------------------------------------

    @FXML
    private void onWebsite() {
        open(URI.create(AboutService.WEBSITE));
    }

    @FXML
    private void onRepository() {
        open(URI.create(AboutService.REPOSITORY));
    }

    @FXML
    private void onIssues() {
        open(URI.create(AboutService.ISSUES));
    }

    @FXML
    private void onLicenses() {
        open(URI.create(AboutService.LICENSES));
    }

    @FXML
    private void onPaypal() {
        open(URI.create(AboutService.PAYPAL));
    }

    @FXML
    private void onDataDir() {
        open(info.dataDir().toUri());
    }

    @FXML
    private void onCopy() {
        ClipboardContent content = new ClipboardContent();
        content.putString(info.asText());
        Clipboard.getSystemClipboard().setContent(content);
        // Rückmeldung im Dialog selbst, die Statusleiste des Hauptfensters liegt dahinter
        copyButton.setText("Systemangaben kopiert");
    }

    @FXML
    private void onClose() {
        ((Stage) window()).close();
    }

    private Window window() {
        return versionLabel.getScene().getWindow();
    }

    private void open(URI uri) {
        BrowserOpener browser = opener.getIfAvailable();
        if (browser == null) {
            statusInfo.warn("Öffnen nicht möglich", uri.toString());
            return;
        }
        browser.open(uri);
    }
}
