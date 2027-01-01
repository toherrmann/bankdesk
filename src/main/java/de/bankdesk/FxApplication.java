package de.bankdesk;

import de.bankdesk.ui.AppIcons;
import de.bankdesk.ui.DialogSizing;
import de.bankdesk.ui.MainWindowSizing;
import de.bankdesk.service.AppRestart;
import de.bankdesk.ui.MasterPasswordDialogController;
import de.bankdesk.ui.RestartWindowController;
import de.bankdesk.ui.Restarter;
import de.bankdesk.ui.UiState;
import de.bankdesk.ui.UiStateBinder;
import javafx.animation.PauseTransition;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Modality;
import javafx.stage.Stage;
import javafx.stage.Window;
import javafx.util.Duration;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

/**
 * Startet Spring und das Hauptfenster. Spring startet gleich in {@link #init()} im Hintergrund (Vorstart,
 * Feature 40) und wartet bei der ersten Datenbankverbindung auf das Masterpasswort ({@link DatabaseGate}).
 * Ist {@code BANKDESK_DB_PASSWORD} gesetzt, kommt es von dort; sonst fragt {@link #start(Stage)} es im Dialog
 * ab, während Spring schon läuft. Bei falschem Passwort bleibt der Dialog offen.
 */
@Slf4j
public class FxApplication extends Application {

    /** Systemproperty für den Starttest der Pakete: nach dem Hauptfenster beenden. */
    static final String SMOKE_TEST = "bankdesk.smoke-test";
    /** Systemproperty, zusätzlich zu {@link #SMOKE_TEST}: statt zu beenden einmal neu starten. */
    static final String SMOKE_RESTART = "bankdesk.smoke-restart";

    private final DatabaseGate gate = new DatabaseGate(AppHome.dataDir());
    private final CompletableFuture<ConfigurableApplicationContext> starting = new CompletableFuture<>();
    private ConfigurableApplicationContext context;
    /** Zustand der Oberfläche (Feature 43), gesetzt mit dem Hauptfenster; beim Beenden gespeichert. */
    private UiState uiState;
    /** Übernimmt Fenster, Spalten und Trenner in {@link #uiState}; gesetzt mit dem Hauptfenster. */
    private Runnable captureUiState;

    @Override
    public void init() throws SQLException, InterruptedException {
        // Läuft im JavaFX-Init-Thread, noch vor start(). Unbehandelte Fehler (auch im FX-Thread)
        // landen im Log statt nur auf der Konsole.
        Thread.setDefaultUncaughtExceptionHandler((thread, error) ->
                log.error("Unbehandelter Fehler im Thread {}", thread.getName(), error));
        startSpringInBackground();
        Optional<String> fromEnvironment = MasterPassword.fromEnvironment(System.getenv());
        if (fromEnvironment.isPresent()) {
            char[] password = fromEnvironment.get().toCharArray();
            try {
                gate.verify(password);
            } finally {
                Arrays.fill(password, '\0');
            }
            context = awaitSpring();
        }
    }

    @Override
    public void start(Stage stage) throws IOException {
        if (context != null) {
            showMain(stage);
        } else {
            askMasterPassword(stage);
        }
    }

    @Override
    public void stop() {
        log.info("BankDesk wird beendet.");
        // hier statt beim Schließen des Fensters: Platform.exit (Update, Starttest) beendet ohne es zu schließen
        saveUiState();
        gate.abort(); // falls Spring noch auf das Passwort wartet
        if (context != null) {
            context.close();
        }
        Platform.exit();
    }

    private void saveUiState() {
        if (captureUiState != null) {
            try {
                captureUiState.run();
                uiState.save();
            } catch (RuntimeException e) {
                log.warn("Zustand der Oberfläche nicht gespeichert", e); // Beenden nie daran scheitern lassen
            }
            captureUiState = null;
        }
    }

    /**
     * Neustart ({@link Restarter}): Wartefenster zeigen, Spring und Datenbank im Hintergrund schließen, das neue BankDesk
     * starten und erst beenden, wenn es sein Fenster zeigt. Klappt das nicht, sagt es das Wartefenster.
     */
    private void restart() {
        if (!AppRestart.available()) {
            Platform.exit();
            return;
        }
        log.info("BankDesk startet neu.");
        saveUiState(); // vor dem Schließen der Fenster
        ConfigurableApplicationContext closing = context;
        context = null; // stop() schließt ihn nicht noch einmal
        Platform.setImplicitExit(false);
        List<Window> open = List.copyOf(Window.getWindows());
        RestartWindowController waiting = RestartWindowController.open();
        open.forEach(Window::hide);
        Thread thread = new Thread(() -> {
            boolean shown = false;
            try {
                closing.close();
                shown = AppRestart.startAndAwaitWindow();
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
            } catch (RuntimeException e) {
                log.error("Neustart fehlgeschlagen", e);
            }
            Platform.runLater(shown ? Platform::exit : waiting::showFailed);
        }, "bankdesk-restart");
        // erst, wenn die geschlossenen Dialoge zurückgekehrt sind: Ihr Code kann noch Services brauchen
        Platform.runLater(thread::start);
    }

    /**
     * Startet Spring im Thread {@code bankdesk-start}. Bis zur ersten Datenbankverbindung läuft der Start ohne
     * Passwort; dort wartet er auf {@link DatabaseGate#verify}. Scheitert er vorher, erfährt es die Sperre.
     */
    private void startSpringInBackground() {
        String[] args = getParameters().getRaw().toArray(new String[0]);
        Thread thread = new Thread(() -> {
            try {
                starting.complete(startSpring(args));
            } catch (Throwable error) {
                gate.fail(error);
                starting.completeExceptionally(error);
            }
        }, "bankdesk-start");
        thread.setDaemon(true);
        thread.start();
    }

    private ConfigurableApplicationContext startSpring(String[] args) {
        SpringApplicationBuilder builder = new SpringApplicationBuilder(BankDeskApplication.class).headless(false)
                .initializers(DatabaseMode.asDatabaseName())
                // Browser öffnen geht nur über die HostServices der laufenden JavaFX-Anwendung.
                .initializers(ctx -> ctx.getBeanFactory().registerSingleton("browserOpener",
                        (de.bankdesk.ui.BrowserOpener) uri -> getHostServices().showDocument(uri.toString())))
                .initializers(ctx -> ctx.getBeanFactory().registerSingleton("restarter", (Restarter) this::restart))
                // nach asDatabaseName, die URL enthält den Datenbanknamen
                .initializers(gate.initializer());
        ConfigurableApplicationContext started = builder.run(args);
        log.info("BankDesk {}, Datenordner {}", started.getEnvironment().getProperty("bankdesk.version", "(Entwicklung)"),
                AppHome.home());
        return started;
    }

    /** Wartet auf den gestarteten Kontext; Fehler des Starts kommen unverpackt. */
    private ConfigurableApplicationContext awaitSpring() throws InterruptedException {
        try {
            return starting.get();
        } catch (ExecutionException e) {
            switch (e.getCause()) {
                case RuntimeException runtime -> throw runtime;
                case Error error -> throw error;
                default -> throw new IllegalStateException(e.getCause());
            }
        }
    }

    private void showMain(Stage stage) throws IOException {
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/main.fxml"));
        // Controller kommen aus dem Spring-Kontext, damit Injection funktioniert
        loader.setControllerFactory(context::getBean);
        Parent root = loader.load();

        stage.setTitle(DatabaseMode.of(context.getEnvironment()) == DatabaseMode.TEST
                ? "BankDesk – Testmodus (Mock-Bank)" : "BankDesk");
        AppIcons.apply(stage);
        stage.setScene(new Scene(root));
        // Fenstergröße, Spaltenbreiten und Trenner vom letzten Mal (Feature 43); übernommen beim Schließen
        uiState = context.getBean(UiState.class);
        Optional<UiState.WindowBounds> saved = uiState.mainWindow();
        Runnable captureViews = UiStateBinder.bind(root, uiState);
        MainWindowSizing.apply(stage, saved);
        stage.show();
        var captureWindow = MainWindowSizing.remember(stage, saved);
        captureUiState = () -> {
            captureViews.run();
            uiState.setMainWindow(captureWindow.get());
        };
        MainWindowSizing.keepOnScreen(stage);
        log.info("Hauptfenster geöffnet.");
        boolean restarted = AppRestart.windowShown();
        if (Boolean.getBoolean(SMOKE_TEST)) {
            // Starttest der Pakete (Release-Workflow, Job smoke): normal beenden wie mit dem Fenster-Schließen, damit
            // auch stop() und das CDS-Archiv beim Beenden geprüft werden; die Pause lässt Hintergrundarbeit anlaufen.
            PauseTransition pause = new PauseTransition(Duration.seconds(3));
            pause.setOnFinished(event -> {
                if (Boolean.getBoolean(SMOKE_RESTART) && !restarted) {
                    log.info("Starttest: BankDesk wird neu gestartet.");
                    restart();
                    return;
                }
                log.info("Starttest: BankDesk wird beendet.");
                Platform.exit();
            });
            pause.play();
        }
    }

    /** Modus vor dem Start von Spring, aus Kommandozeile, Systemproperty und Umgebung. */
    private DatabaseMode mode() {
        return DatabaseMode.detect(List.copyOf(getParameters().getRaw()), System.getenv(), System.getProperties());
    }

    /** Masterpasswort-Dialog; läuft vor Spring, deshalb nicht über DialogService. */
    private void askMasterPassword(Stage mainStage) throws IOException {
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/master-password-dialog.fxml"));
        Parent root = loader.load();
        MasterPasswordDialogController controller = loader.getController();

        DatabaseMode mode = mode();
        Stage dialog = new Stage();
        dialog.initModality(Modality.APPLICATION_MODAL);
        dialog.setTitle(mode == DatabaseMode.TEST ? "BankDesk – Masterpasswort (Testmodus)" : "BankDesk – Masterpasswort");
        AppIcons.apply(dialog);
        dialog.setResizable(false);
        dialog.setScene(new Scene(root));
        DialogSizing.fitHeightToContent(dialog);
        dialog.setOnCloseRequest(event -> {
            if (controller.isBusy()) {
                event.consume(); // Spring startet gerade; erst Ergebnis abwarten
            } else {
                gate.abort();
                Platform.exit();
            }
        });

        boolean newDatabase = !MasterPassword.databaseExists(AppHome.dataDir(), mode);
        // Das char[] gilt nur während des Aufrufs, openDatabase arbeitet mit einer Kopie.
        controller.init(newDatabase,
                password -> openDatabase(password.clone(), controller, dialog, mainStage),
                () -> {
                    gate.abort();
                    Platform.exit();
                });
        dialog.show();
        AppRestart.windowShown();
    }

    /**
     * Prüft das Masterpasswort im Hintergrund, damit der Dialog bedienbar bleibt, und wartet dann auf den
     * schon laufenden Start von Spring. Ein falsches Passwort lässt die Sperre zu; der Dialog fragt erneut.
     *
     * @param password Kopie aus dem Dialog, wird hier überschrieben
     */
    private void openDatabase(char[] password, MasterPasswordDialogController controller, Stage dialog, Stage mainStage) {
        controller.showBusy(DatabaseEncryption.needsEncryption(AppHome.dataDir(), mode())
                ? "Datenbank wird verschlüsselt (einmalig) …" : "Datenbank wird geöffnet …");
        Task<ConfigurableApplicationContext> task = new Task<>() {
            @Override
            protected ConfigurableApplicationContext call() throws SQLException, InterruptedException {
                try {
                    gate.verify(password);
                } finally {
                    Arrays.fill(password, '\0');
                }
                return awaitSpring();
            }
        };
        task.setOnSucceeded(event -> {
            context = task.getValue();
            try {
                showMain(mainStage);
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            // Erst nach dem Hauptfenster schließen, sonst beendet implicitExit die Anwendung.
            dialog.close();
        });
        task.setOnFailed(event -> {
            Throwable error = task.getException();
            if (MasterPassword.isWrongPassword(error)) {
                log.warn("Datenbank nicht geöffnet: falsches Masterpasswort.");
                controller.showError("Das Masterpasswort ist falsch.");
            } else if (error instanceof UncheckedIOException encryption) {
                // Umstellung auf AES gescheitert (z. B. Datei gerade geöffnet); das Original ist unverändert.
                log.error("Datenbank konnte nicht verschlüsselt werden.", error);
                controller.showError(encryption.getMessage());
            } else {
                log.error("Datenbank konnte nicht geöffnet werden.", error);
                controller.showError("Die Datenbank konnte nicht geöffnet werden. Details stehen im Log.");
            }
        });
        Thread thread = new Thread(task, "bankdesk-passwort");
        thread.setDaemon(true);
        thread.start();
    }
}
