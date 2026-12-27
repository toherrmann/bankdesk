package de.bankdesk;

import lombok.experimental.UtilityClass;
import org.springframework.context.ApplicationContextInitializer;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.ConfigurableEnvironment;
import org.springframework.core.env.MapPropertySource;

import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.SQLException;
import java.util.Arrays;
import java.util.Locale;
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

    /** SQLState für "ungültige Anmeldedaten"; H2 meldet so ein falsches Passwort (Fehlercode 28000). */
    private static final String SQLSTATE_INVALID_AUTHORIZATION = "28000";

    /**
     * H2-Fehler „Verschlüsselungsfehler in Datei“: Bei {@code CIPHER=AES} passt das Dateipasswort nicht, also
     * das Masterpasswort (Feature 38); das Benutzerpasswort prüft H2 erst danach.
     */
    private static final int H2_FILE_ENCRYPTION_ERROR = 90049;

    /** Passwort aus der Umgebung; fehlt die Variable oder ist sie leer, ist das Ergebnis leer. */
    static Optional<String> fromEnvironment(Map<String, String> env) {
        return Optional.ofNullable(env.get(ENV_VARIABLE)).filter(value -> !value.isBlank());
    }

    /** Gibt es die Datenbank des Modus schon? Sonst wird das Masterpasswort neu festgelegt. */
    static boolean databaseExists(Path dataDir, DatabaseMode mode) {
        return Files.exists(dataDir.resolve(mode.fileName()));
    }

    /** Ist der Start an einem falschen Passwort gescheitert? Hikari, Flyway und Spring verpacken den H2-Fehler. */
    static boolean isWrongPassword(Throwable error) {
        for (Throwable cause = error; cause != null; cause = cause.getCause() == cause ? null : cause.getCause()) {
            if (cause instanceof SQLException sql && (SQLSTATE_INVALID_AUTHORIZATION.equals(sql.getSQLState())
                    || sql.getErrorCode() == H2_FILE_ENCRYPTION_ERROR)) {
                return true;
            }
        }
        return false;
    }

    /**
     * Setzt das Passwort mit höchster Priorität als {@code spring.datasource.password}. Es liegt damit
     * als String im Spring-Environment, solange die Anwendung läuft; Hikari braucht es als String.
     * Ist die Datei-Datenbank verschlüsselt ({@code CIPHER=} in {@code spring.datasource.url}), wird daraus
     * „Dateipasswort Leerzeichen Masterpasswort“ ({@link DatabaseKey#jdbcPassword}); In-Memory-Datenbanken
     * der Tests bekommen das Passwort unverändert.
     */
    static ApplicationContextInitializer<ConfigurableApplicationContext> asDatasourcePassword(String password) {
        return context -> {
            ConfigurableEnvironment environment = context.getEnvironment();
            String url = environment.getProperty("spring.datasource.url", "");
            String value = password;
            if (url.toUpperCase(Locale.ROOT).contains(";CIPHER=")) {
                char[] master = password.toCharArray();
                char[] jdbc = DatabaseKey.jdbcPassword(master, DatabaseMode.of(environment));
                value = new String(jdbc);
                Arrays.fill(master, '\0');
                Arrays.fill(jdbc, '\0');
            }
            environment.getPropertySources().addFirst(
                    new MapPropertySource("bankdesk-masterpasswort", Map.of("spring.datasource.password", value)));
        };
    }
}
