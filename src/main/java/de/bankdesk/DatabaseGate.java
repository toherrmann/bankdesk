package de.bankdesk;

import com.zaxxer.hikari.HikariDataSource;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.datasource.DelegatingDataSource;

import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Locale;
import java.util.Properties;
import java.util.concurrent.CancellationException;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ExecutionException;

/**
 * Sperre vor der Datenbank für den Vorstart (Feature 40): Spring startet schon, während der Benutzer das
 * Masterpasswort tippt, und wartet erst bei der ersten Datenbankverbindung (Flyway) auf das Passwort.
 * {@link #verify} prüft das Passwort vorher mit einer eigenen Verbindung; erst ein richtiges Passwort öffnet
 * die Sperre. Ein falsches lässt sie geschlossen, der Dialog fragt erneut, ohne Spring neu zu starten.
 *
 * <p>Keine Spring-Bean: {@link #initializer()} wird nur von {@link FxApplication} eingehängt, Tests und
 * {@code DemoApp} bleiben ohne Sperre. Das zusammengesetzte Passwort (bei {@code CIPHER=AES}
 * {@link DatabaseKey#jdbcPassword}) geht nur an Hikari, nie ins Environment oder ins Log.
 */
@Slf4j
public class DatabaseGate {

    /** Datenbank, wie Spring sie aus der Konfiguration auflöst. */
    record Target(String url, String user, DatabaseMode mode) {

        boolean encrypted() {
            return url.toUpperCase(Locale.ROOT).contains(";CIPHER=");
        }
    }

    private final Path dataDir;
    private final CompletableFuture<Target> target = new CompletableFuture<>();
    private final CompletableFuture<String> password = new CompletableFuture<>();
    /** Verbindung aus {@link #verify}; bleibt offen, bis Hikari verbunden ist, sonst öffnet H2 die Datei zweimal. */
    private volatile Connection verified;

    /** @param dataDir Ordner der Datenbankdateien (für die Umstellung älterer Dateien auf AES) */
    public DatabaseGate(Path dataDir) {
        this.dataDir = dataDir;
    }

    /**
     * Meldet die Datenbank aus dem Environment und hängt die Sperre vor die Datenquelle. Muss nach
     * {@link DatabaseMode#asDatabaseName()} laufen, weil die URL den Datenbanknamen enthält.
     */
    public ApplicationContextInitializer<ConfigurableApplicationContext> initializer() {
        return context -> {
            Environment environment = context.getEnvironment();
            target.complete(new Target(environment.getProperty("spring.datasource.url", ""),
                    environment.getProperty("spring.datasource.username", DatabaseEncryption.USER),
                    DatabaseMode.of(environment)));
            context.getBeanFactory().addBeanPostProcessor(new BeanPostProcessor() {
                @Override
                public Object postProcessAfterInitialization(Object bean, String beanName) {
                    return bean instanceof HikariDataSource hikari ? new GatedDataSource(hikari) : bean;
                }
            });
        };
    }

    /**
     * Prüft das Masterpasswort und öffnet bei Erfolg die Sperre. Wartet, bis Spring die Konfiguration gelesen
     * hat, stellt eine ältere Klartext-Datei auf AES um und öffnet probehalber eine Verbindung; eine neue
     * Datenbank legt H2 dabei gleich verschlüsselt an.
     *
     * @throws SQLException falsches Passwort ({@link MasterPassword#isWrongPassword}) oder Datenbankfehler;
     *                      die Sperre bleibt dann geschlossen
     */
    public void verify(char[] masterPassword) throws SQLException, InterruptedException {
        Target database = await(target);
        DatabaseEncryption.encryptIfNeeded(dataDir, database.mode(), masterPassword);
        char[] jdbc = database.encrypted() ? DatabaseKey.jdbcPassword(masterPassword, database.mode())
                : masterPassword.clone();
        // Hikari braucht einen String. Vor dem Verbinden anlegen: H2 überschreibt das char[] beim Anmelden.
        String forHikari = new String(jdbc);
        try {
            Properties properties = new Properties();
            properties.setProperty("user", database.user());
            properties.put("password", jdbc);
            Connection connection = DriverManager.getConnection(database.url(), properties);
            try (Statement statement = connection.createStatement()) {
                statement.execute("SELECT 1");
            } catch (SQLException e) {
                connection.close();
                throw e;
            }
            verified = connection;
            log.info("Masterpasswort geprüft, Datenbank {} wird geöffnet.", database.mode().databaseName());
            password.complete(forHikari);
        } finally {
            Arrays.fill(jdbc, '\0');
        }
    }

    /** Der Start ist gescheitert: {@link #verify} und die wartende Datenquelle geben auf. */
    public void fail(Throwable error) {
        target.completeExceptionally(error);
        password.completeExceptionally(error);
        closeVerified();
    }

    private void closeVerified() {
        Connection connection = verified;
        verified = null;
        if (connection != null) {
            try {
                connection.close();
            } catch (SQLException e) {
                // nur die Prüfverbindung; die Datenbank bleibt über Hikari offen
            }
        }
    }

    /** Dialog geschlossen: Der wartende Start bricht ab. */
    public void abort() {
        fail(new CancellationException("Masterpasswort-Dialog geschlossen."));
    }

    private static <T> T await(CompletableFuture<T> future) throws SQLException, InterruptedException {
        try {
            return future.get();
        } catch (ExecutionException e) {
            switch (e.getCause()) {
                case SQLException sql -> throw sql;
                case RuntimeException runtime -> throw runtime;
                case Error error -> throw error;
                default -> throw new IllegalStateException(e.getCause());
            }
        }
    }

    /**
     * Datenquelle, deren erste Verbindung auf das geprüfte Passwort wartet. Hikari startet den Pool erst bei
     * der ersten Verbindung, deshalb lässt sich das Passwort bis dahin noch setzen.
     */
    private final class GatedDataSource extends DelegatingDataSource {

        private final HikariDataSource hikari;
        private volatile boolean open;

        GatedDataSource(HikariDataSource hikari) {
            super(hikari);
            this.hikari = hikari;
        }

        @Override
        public Connection getConnection() throws SQLException {
            openGate();
            Connection connection = super.getConnection();
            closeVerified();
            return connection;
        }

        @Override
        public Connection getConnection(String username, String pass) throws SQLException {
            openGate();
            Connection connection = super.getConnection(username, pass);
            closeVerified();
            return connection;
        }

        private void openGate() throws SQLException {
            if (open) {
                return;
            }
            synchronized (this) {
                if (!open) {
                    try {
                        hikari.setPassword(await(password));
                    } catch (InterruptedException e) {
                        Thread.currentThread().interrupt();
                        throw new SQLException("Start der Datenbank unterbrochen.", e);
                    }
                    open = true;
                }
            }
        }
    }
}
