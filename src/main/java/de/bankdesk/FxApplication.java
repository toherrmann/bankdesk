package de.bankdesk;

import de.bankdesk.ui.AppIcons;
import de.bankdesk.ui.DialogSizing;
import de.bankdesk.ui.MainWindowSizing;
import de.bankdesk.ui.MasterPasswordDialogController;
import javafx.application.Application;
import javafx.application.Platform;
import javafx.concurrent.Task;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Modality;
import javafx.stage.Stage;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.List;
import java.util.Optional;

/**
 * Startet Spring und das Hauptfenster. Ist {@code BANKDESK_DB_PASSWORD} gesetzt, startet Spring wie
 * gewohnt in {@link #init()}. Sonst fragt {@link #start(Stage)} zuerst das Masterpasswort ab und
 * startet Spring damit im Hintergrund; bei falschem Passwort bleibt der Dialog offen.
 */
@Slf4j
public class FxApplication extends Application {

    private ConfigurableApplicationContext context;

    @Override
    public void init() throws SQLException {
        // Läuft im JavaFX-Init-Thread, noch vor start(). Unbehandelte Fehler (auch im FX-Thread)
        // landen im Log statt nur auf der Konsole.
        Thread.setDefaultUncaughtExceptionHandler((thread, error) ->
                log.error("Unbehandelter Fehler im Thread {}", thread.getName(), error));
        Optional<String> fromEnvironment = MasterPassword.fromEnvironment(System.getenv());
        if (fromEnvironment.isPresent()) {
            String password = fromEnvironment.get();
            encryptIfNeeded(password);
            context = startSpring(password);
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
        if (context != null) {
            context.close();
        }
        Platform.exit();
    }

    /** @param password Masterpasswort aus dem Dialog oder aus BANKDESK_DB_PASSWORD */
    private ConfigurableApplicationContext startSpring(String password) {
        SpringApplicationBuilder builder = new SpringApplicationBuilder(BankDeskApplication.class).headless(false)
                .initializers(DatabaseMode.asDatabaseName())
                // Browser öffnen geht nur über die HostServices der laufenden JavaFX-Anwendung.
                .initializers(ctx -> ctx.getBeanFactory().registerSingleton("browserOpener",
                        (de.bankdesk.ui.BrowserOpener) uri -> getHostServices().showDocument(uri.toString())))
                .initializers(MasterPassword.asDatasourcePassword(password));
        ConfigurableApplicationContext started = builder.run(getParameters().getRaw().toArray(new String[0]));
        log.info("BankDesk {}, Datenordner {}", started.getEnvironment().getProperty("bankdesk.version", "(Entwicklung)"),
                AppHome.home());
        return started;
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
        MainWindowSizing.apply(stage);
        stage.show();
        MainWindowSizing.keepOnScreen(stage);
        log.info("Hauptfenster geöffnet.");
    }

    /** Modus vor dem Start von Spring, aus Kommandozeile, Systemproperty und Umgebung. */
    private DatabaseMode mode() {
        return DatabaseMode.detect(List.copyOf(getParameters().getRaw()), System.getenv(), System.getProperties());
    }

    /** Stellt eine ältere, unverschlüsselte Datenbankdatei vor dem Start von Spring auf AES um (Feature 38). */
    private void encryptIfNeeded(String password) throws SQLException {
        char[] master = password.toCharArray();
        try {
            DatabaseEncryption.encryptIfNeeded(AppHome.dataDir(), mode(), master);
        } finally {
            Arrays.fill(master, '\0');
        }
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
                Platform.exit();
            }
        });

        boolean newDatabase = !MasterPassword.databaseExists(AppHome.dataDir(), mode);
        // Das char[] gilt nur während des Aufrufs; als String braucht es Hikari ohnehin.
        controller.init(newDatabase,
                password -> openDatabase(new String(password), controller, dialog, mainStage),
                Platform::exit);
        dialog.show();
    }

    /** Startet Spring mit dem Masterpasswort im Hintergrund, damit der Dialog bedienbar bleibt. */
    private void openDatabase(String password, MasterPasswordDialogController controller, Stage dialog, Stage mainStage) {
        controller.showBusy(DatabaseEncryption.needsEncryption(AppHome.dataDir(), mode())
                ? "Datenbank wird verschlüsselt (einmalig) …" : "Datenbank wird geöffnet …");
        Task<ConfigurableApplicationContext> task = new Task<>() {
            @Override
            protected ConfigurableApplicationContext call() throws SQLException {
                encryptIfNeeded(password);
                return startSpring(password);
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
        Thread thread = new Thread(task, "bankdesk-start");
        thread.setDaemon(true);
        thread.start();
    }
}
