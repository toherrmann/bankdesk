package de.bankdesk;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.TimeUnit;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/** Testdaten sind keine echten Passwörter. */
class MasterPasswordTest {

    @Test
    void passwortAusUmgebungsvariable() {
        assertThat(MasterPassword.fromEnvironment(Map.of("BANKDESK_DB_PASSWORD", "geheim-123"))).contains("geheim-123");
    }

    @Test
    void fehlendeOderLeereVariableZaehltAlsNichtGesetzt() {
        assertThat(MasterPassword.fromEnvironment(Map.of())).isEmpty();
        assertThat(MasterPassword.fromEnvironment(Map.of("BANKDESK_DB_PASSWORD", ""))).isEmpty();
        assertThat(MasterPassword.fromEnvironment(Map.of("BANKDESK_DB_PASSWORD", "   "))).isEmpty();
    }

    @Test
    void erkenntVorhandeneDatenbankdateiJeModus(@TempDir Path dir) throws IOException {
        assertThat(MasterPassword.databaseExists(dir, DatabaseMode.PRODUCTION)).isFalse();

        Files.createFile(dir.resolve("bankdesk.mv.db"));

        assertThat(MasterPassword.databaseExists(dir, DatabaseMode.PRODUCTION)).isTrue();
        assertThat(MasterPassword.databaseExists(dir, DatabaseMode.TEST)).isFalse();

        Files.createFile(dir.resolve("bankdesk-test.mv.db"));

        assertThat(MasterPassword.databaseExists(dir, DatabaseMode.TEST)).isTrue();
    }

    @Test
    void erkenntFalschesPasswortAuchVerpackt() throws SQLException {
        String url = "jdbc:h2:mem:masterpasswort-test;DB_CLOSE_DELAY=-1";
        try (Connection ignored = DriverManager.getConnection(url, "bankdesk", "richtig-123")) {
            Throwable wrong = catchThrowable(() -> DriverManager.getConnection(url, "bankdesk", "falsch-456").close());

            assertThat(wrong).isInstanceOf(SQLException.class);
            assertThat(MasterPassword.isWrongPassword(wrong)).isTrue();
            // So kommt der Fehler beim Start an: verpackt von Hikari, Flyway und Spring
            assertThat(MasterPassword.isWrongPassword(
                    new IllegalStateException("Start fehlgeschlagen", new RuntimeException(wrong)))).isTrue();
        }
    }

    @Test
    void andereFehlerSindKeinFalschesPasswort() {
        assertThat(MasterPassword.isWrongPassword(new SQLException("Datei gesperrt", "HY000", 90020))).isFalse();
        assertThat(MasterPassword.isWrongPassword(new IllegalStateException("anderer Fehler"))).isFalse();
    }

    /** Wie beim Start der Anwendung: Hikari, Flyway und JPA gegen eine Datei-Datenbank. */
    @Test
    void springStartMitFalschemPasswortWirdErkannt(@TempDir Path dir) throws Exception {
        String url = "jdbc:h2:file:" + dir.resolve("bankdesk").toAbsolutePath();
        DriverManager.getConnection(url, "bankdesk", "richtig-123").close();

        Throwable error = catchThrowable(() -> startDatabase(url, "falsch-456").close());

        assertThat(error).isNotNull();
        assertThat(MasterPassword.isWrongPassword(error)).isTrue();

        try (ConfigurableApplicationContext context = startDatabase(url, "richtig-123")) {
            assertThat(context.isActive()).isTrue();
        }
    }

    /** Feature 38: verschlüsselte Datei, Masterpasswort mit Leerzeichen; falsches Passwort wird erkannt. */
    @Test
    void springStartMitVerschluesselterDatenbank(@TempDir Path dir) throws Exception {
        String url = "jdbc:h2:file:" + dir.resolve("bankdesk").toAbsolutePath() + ";CIPHER=AES";

        try (ConfigurableApplicationContext context = startDatabase(url, "richtig mit leerzeichen")) {
            assertThat(context.isActive()).isTrue();
        }

        Throwable error = catchThrowable(() -> startDatabase(url, "richtig").close());
        assertThat(MasterPassword.isWrongPassword(error)).isTrue();

        try (ConfigurableApplicationContext context = startDatabase(url, "richtig mit leerzeichen")) {
            assertThat(context.isActive()).isTrue();
        }
    }

    /**
     * Startet wie {@link FxApplication}: Spring läuft vorab im Hintergrund, {@link DatabaseGate#verify} prüft das
     * Passwort; bei falschem Passwort wird der wartende Start abgebrochen und der Fehler von verify geworfen.
     */
    static ConfigurableApplicationContext startDatabase(String url, String password) throws Exception {
        Path dataDir = Path.of(url.replaceFirst("^jdbc:h2:file:", "").replaceFirst(";.*$", "")).getParent();
        DatabaseGate gate = new DatabaseGate(dataDir);
        CompletableFuture<ConfigurableApplicationContext> started = CompletableFuture.supplyAsync(() -> {
            try {
                return new SpringApplicationBuilder(DatabaseOnly.class)
                        .web(WebApplicationType.NONE)
                        .logStartupInfo(false)
                        .initializers(gate.initializer())
                        .run("--spring.datasource.url=" + url, "--spring.datasource.username=bankdesk",
                                "--spring.datasource.password=aus-der-konfiguration");
            } catch (RuntimeException e) {
                gate.fail(e);
                throw e;
            }
        });
        try {
            gate.verify(password.toCharArray());
        } catch (Exception e) {
            gate.abort();
            catchThrowable(started::join);
            throw e;
        }
        return started.get(60, TimeUnit.SECONDS);
    }

    /** Nur Autokonfiguration (Datenquelle, Flyway, JPA), keine Komponenten der Oberfläche. */
    @Configuration
    @EnableAutoConfiguration
    public static class DatabaseOnly {
    }
}
