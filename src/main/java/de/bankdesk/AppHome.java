package de.bankdesk;

import lombok.experimental.UtilityClass;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.Map;
import java.util.Properties;

/**
 * Ordner für Datenbank, Passports, Kontoauszüge, Logs und {@code application-local.properties}
 * ({@code bankdesk.home}). Keine Spring-Bean, weil Masterpasswort-Dialog und Logback ihn vor Spring brauchen.
 * <p>
 * Rangfolge: Systemproperty {@code bankdesk.home}; läuft BankDesk aus einem installierten Paket (jpackage-Starter,
 * erkennbar an {@code jpackage.app-path}), der übliche Ordner des Betriebssystems für Anwendungsdaten, weil der
 * Programmordner schreibgeschützt sein kann; sonst der Arbeitsordner (Entwicklung mit {@code ./gradlew bootRun}).
 */
@UtilityClass
public class AppHome {

    public static final String PROPERTY = "bankdesk.home";
    static final String JPACKAGE_PROPERTY = "jpackage.app-path";

    /** Ordner nach der Rangfolge oben (nicht angelegt). */
    static Path resolve(Properties systemProperties, Map<String, String> env) {
        String explicit = systemProperties.getProperty(PROPERTY);
        if (explicit != null && !explicit.isBlank()) {
            return Path.of(explicit).toAbsolutePath().normalize();
        }
        if (systemProperties.getProperty(JPACKAGE_PROPERTY) == null) {
            return Path.of("").toAbsolutePath();
        }
        Path userHome = Path.of(systemProperties.getProperty("user.home"));
        String os = systemProperties.getProperty("os.name", "").toLowerCase(Locale.ROOT);
        if (os.startsWith("windows")) {
            String localAppData = env.get("LOCALAPPDATA");
            Path base = localAppData != null && !localAppData.isBlank()
                    ? Path.of(localAppData) : userHome.resolve("AppData").resolve("Local");
            return base.resolve("BankDesk");
        }
        if (os.startsWith("mac")) {
            return userHome.resolve("Library").resolve("Application Support").resolve("BankDesk");
        }
        String xdg = env.get("XDG_DATA_HOME");
        Path base = xdg != null && !xdg.isBlank() ? Path.of(xdg) : userHome.resolve(".local").resolve("share");
        return base.resolve("bankdesk");
    }

    /**
     * Legt den Ordner an und setzt ihn als Systemproperty {@code bankdesk.home}, damit Spring und Logback
     * {@code ${bankdesk.home}} auflösen. Aufruf ganz am Anfang von {@code main}.
     */
    static Path initialize() {
        Path home = resolve(System.getProperties(), System.getenv());
        try {
            Files.createDirectories(home);
        } catch (IOException e) {
            throw new UncheckedIOException("Datenordner konnte nicht angelegt werden: " + home, e);
        }
        System.setProperty(PROPERTY, home.toString());
        return home;
    }

    /** Aktueller Ordner (nach {@link #initialize()}). */
    public static Path home() {
        return resolve(System.getProperties(), System.getenv());
    }

    /** Ordner der H2-Datenbank; muss zu {@code spring.datasource.url} in application.yaml passen. */
    static Path dataDir() {
        return home().resolve("data");
    }
}
