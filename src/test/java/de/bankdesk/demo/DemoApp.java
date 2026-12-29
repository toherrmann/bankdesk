package de.bankdesk.demo;

import de.bankdesk.BankDeskApplication;
import de.bankdesk.service.PinStore;
import de.bankdesk.ui.BrowserOpener;
import javafx.application.Platform;
import javafx.fxml.FXMLLoader;
import javafx.scene.Parent;
import javafx.scene.Scene;
import javafx.stage.Stage;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.support.GenericApplicationContext;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.util.Map;
import java.util.Optional;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Startet BankDesk für die Demo-Aufnahme wie {@code FxApplication}: Spring-Kontext mit der Mock-Bank und einer
 * In-Memory-Datenbank (Test-{@code application.yaml}), Hauptfenster in fester Größe. Statt des Schlüsselbunds
 * merkt sich ein {@link PinStore} im Speicher die PIN, damit der PIN-Dialog nur beim ersten Abruf erscheint.
 */
final class DemoApp {

    final ConfigurableApplicationContext context;
    final Stage stage;

    private DemoApp(ConfigurableApplicationContext context, Stage stage) {
        this.context = context;
        this.stage = stage;
    }

    static DemoApp start(int width, int height) {
        ConfigurableApplicationContext context = new SpringApplicationBuilder(BankDeskApplication.class)
                .headless(false)
                .properties(Map.of(
                        "bankdesk.mock.delay-ms", "700",
                        "bankdesk.statements.dir", DemoGifs.OUT.resolve("kontoauszuege").toString(),
                        "spring.datasource.url", "jdbc:h2:mem:bankdesk-demo;DB_CLOSE_DELAY=-1",
                        "logging.level.root", "WARN",
                        "bankdesk.ui-state.enabled", "false"))
                .initializers(ctx -> {
                    ctx.getBeanFactory().registerSingleton("browserOpener", (BrowserOpener) uri -> { });
                    ((GenericApplicationContext) ctx).registerBean("demoPinStore", PinStore.class,
                            MemoryPinStore::new, definition -> definition.setPrimary(true));
                })
                .run();
        Stage stage = Fx.call(() -> {
            FXMLLoader loader = new FXMLLoader(DemoApp.class.getResource("/fxml/main.fxml"));
            loader.setControllerFactory(context::getBean);
            Parent root;
            try {
                root = loader.load();
            } catch (IOException e) {
                throw new UncheckedIOException(e);
            }
            Stage main = new Stage();
            main.setTitle("BankDesk");
            main.setScene(new Scene(root, width, height));
            main.setX(0);
            main.setY(0);
            main.show();
            return main;
        });
        Fx.settle();
        return new DemoApp(context, stage);
    }

    void stop() {
        Fx.run(stage::close);
        context.close();
        Platform.exit();
    }

    /** PIN nur im Speicher der Demo; nie im echten Schlüsselbund. */
    private static final class MemoryPinStore implements PinStore {
        private final Map<String, char[]> pins = new ConcurrentHashMap<>();

        @Override
        public boolean isAvailable() {
            return true;
        }

        @Override
        public Optional<char[]> load(String bankCode, String userId) {
            return Optional.ofNullable(pins.get(bankCode + "/" + userId)).map(char[]::clone);
        }

        @Override
        public void save(String bankCode, String userId, char[] pin) {
            pins.put(bankCode + "/" + userId, pin.clone());
        }

        @Override
        public void delete(String bankCode, String userId) {
            pins.remove(bankCode + "/" + userId);
        }
    }
}
