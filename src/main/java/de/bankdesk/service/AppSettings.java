package de.bankdesk.service;

import de.bankdesk.AppHome;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

/**
 * Einstellungen des Programms (nicht der Bankdaten) in {@code ${bankdesk.home}/settings.properties}: gelten für beide
 * Starter (echte Banken und Testbank), unabhängig von der Datenbank. Nichts Geheimes darin.
 */
@Slf4j
@Component
public class AppSettings {

    static final String CHECK_UPDATES = "updates.check-on-start";

    private final Path file;

    @Autowired
    public AppSettings() {
        this(AppHome.home().resolve("settings.properties"));
    }

    AppSettings(Path file) {
        this.file = file;
    }

    /** Beim Start nach Updates suchen (Vorgabe an). */
    public synchronized boolean checkUpdatesOnStart() {
        return Boolean.parseBoolean(load().getProperty(CHECK_UPDATES, "true"));
    }

    public synchronized void setCheckUpdatesOnStart(boolean check) {
        Properties properties = load();
        properties.setProperty(CHECK_UPDATES, Boolean.toString(check));
        store(properties);
    }

    private Properties load() {
        Properties properties = new Properties();
        if (Files.isRegularFile(file)) {
            try (InputStream in = Files.newInputStream(file)) {
                properties.load(in);
            } catch (IOException e) {
                log.warn("Einstellungen nicht lesbar, es gelten die Vorgaben", e);
            }
        }
        return properties;
    }

    private void store(Properties properties) {
        try {
            Files.createDirectories(file.toAbsolutePath().getParent());
            Path temp = Files.createTempFile(file.toAbsolutePath().getParent(), "settings", ".tmp");
            try (OutputStream out = Files.newOutputStream(temp)) {
                properties.store(out, "BankDesk-Einstellungen");
            }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.warn("Einstellungen nicht gespeichert", e);
        }
    }
}
