package de.bankdesk;

import lombok.experimental.UtilityClass;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.MapPropertySource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Map;
import java.util.Optional;

/**
 * Passwort der H2-Datenbank ("Masterpasswort"). Kommt aus {@code BANKDESK_DB_PASSWORD} oder,
 * wenn die Variable fehlt, aus dem Dialog beim Start ({@link FxApplication}). Keine Spring-Bean,
 * weil das Passwort gebraucht wird, bevor der Spring-Kontext startet. Das Passwort wird nie
 * gespeichert oder geloggt.
 */
@UtilityClass
public class MasterPassword {

    static final String ENV_VARIABLE = "BANKDESK_DB_PASSWORD";

    /** Ordner und Datei der Datenbank; muss zu {@code spring.datasource.url} in application.yaml passen. */
    static final Path DATA_DIR = Path.of("data");
    private static final String DATABASE_FILE = "bankdesk.mv.db";

    /** SQLState für "ungültige Anmeldedaten"; H2 meldet so ein falsches Passwort (Fehlercode 28000). */
    private static final String SQLSTATE_INVALID_AUTHORIZATION = "28000";

    /** Passwort aus der Umgebung; fehlt die Variable oder ist sie leer, ist das Ergebnis leer. */
    static Optional<String> fromEnvironment(Map<String, String> env) {
        return Optional.ofNullable(env.get(ENV_VARIABLE)).filter(value -> !value.isBlank());
    }

    /** Gibt es die Datenbank schon? Sonst wird das Masterpasswort neu festgelegt. */
    static boolean databaseExists(Path dataDir) {
        return Files.exists(dataDir.resolve(DATABASE_FILE));
    }

    /** Ist der Start an einem falschen Passwort gescheitert? Hikari, Flyway und Spring verpacken den H2-Fehler. */
    static boolean isWrongPassword(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof SQLException sql && SQLSTATE_INVALID_AUTHORIZATION.equals(sql.getSQLState())) {
                return true;
            }
        }
        return false;
    }

    /**
     * Setzt das Passwort mit höchster Priorität als {@code spring.datasource.password}. Es liegt damit
     * als String im Spring-Environment, solange die Anwendung läuft; Hikari braucht es als String.
     */
    static ApplicationContextInitializer<ConfigurableApplicationContext> asDatasourcePassword(String password) {
        return context -> context.getEnvironment().getPropertySources().addFirst(
                new MapPropertySource("bankdesk-masterpasswort", Map.of("spring.datasource.password", password)));
    }
}
