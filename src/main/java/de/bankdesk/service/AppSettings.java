package de.bankdesk.service;

import de.bankdesk.AppHome;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.util.Properties;

/**
 * Einstellungen des Programms (nicht der Bankdaten) in {@code ${bankdesk.home}/settings.properties}: gelten für beide
 * Starter (echte Banken und Testbank), unabhängig von der Datenbank. Nichts Geheimes darin.
 */
@Component
public class AppSettings {

    static final String CHECK_UPDATES = "updates.check-on-start";

    private final PropertiesFile file;

    @Autowired
    public AppSettings() {
        this(AppHome.home().resolve("settings.properties"));
    }

    AppSettings(Path file) {
        this.file = new PropertiesFile(file, "BankDesk-Einstellungen");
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
        return file.load();
    }

    private void store(Properties properties) {
        file.store(properties);
    }
}
