package de.bankdesk;

import javafx.application.Application;
import lombok.extern.slf4j.Slf4j;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;

import java.io.IOException;

@Slf4j
public class FxApplication extends Application {

    private ConfigurableApplicationContext context;

    @Override
    public void init() {
        // Läuft im JavaFX-Init-Thread, noch vor start(). Unbehandelte Fehler (auch im FX-Thread)
        // landen im Log statt nur auf der Konsole.
        Thread.setDefaultUncaughtExceptionHandler((thread, error) ->
                log.error("Unbehandelter Fehler im Thread {}", thread.getName(), error));
        context = new SpringApplicationBuilder(BankDeskApplication.class)
                .headless(false)
                .run(getParameters().getRaw().toArray(new String[0]));
    }

    @Override
    public void start(Stage stage) throws IOException {
        FXMLLoader loader = new FXMLLoader(getClass().getResource("/fxml/main.fxml"));
        // Controller kommen aus dem Spring-Kontext, damit Injection funktioniert
        loader.setControllerFactory(context::getBean);
        Parent root = loader.load();

        stage.setTitle("BankDesk");
        stage.setScene(new Scene(root));
        stage.show();
        log.info("Hauptfenster geöffnet.");
    }

    @Override
    public void stop() {
        log.info("BankDesk wird beendet.");
        context.close();
        Platform.exit();
    }
}
