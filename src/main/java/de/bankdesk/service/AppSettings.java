package de.bankdesk.service;

import de.bankdesk.AppHome;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.nio.file.Path;
import java.time.LocalDateTime;
import java.time.format.DateTimeParseException;
import java.util.Optional;
import java.util.Properties;

/**
 * Einstellungen des Programms (nicht der Bankdaten) in {@code ${bankdesk.home}/settings.properties}: gelten für beide
 * Starter (echte Banken und Testbank), unabhängig von der Datenbank. Nichts Geheimes darin.
 */
@Component
public class AppSettings {

    static final String CHECK_UPDATES = "updates.check-on-start";
    private static final String BACKUP_DIR = "backup.dir";
    private static final String LAST_BACKUP = "backup.last.";

    private final PropertiesFile file;

    @Autowired
    public AppSettings() {
        this(AppHome.home().resolve("settings.properties"));
    }

    /** Mit eigener Datei (Tests). */
    public AppSettings(Path file) {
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

    /** Zeitpunkt der letzten Datensicherung dieser Datenbank (Erinnerung in der Statusleiste). */
    public synchronized Optional<LocalDateTime> lastBackup(String database) {
        try {
            return Optional.ofNullable(load().getProperty(LAST_BACKUP + database)).map(LocalDateTime::parse);
        } catch (DateTimeParseException e) {
            return Optional.empty();
        }
    }

    public synchronized void setLastBackup(String database, LocalDateTime time) {
        Properties properties = load();
        properties.setProperty(LAST_BACKUP + database, time.toString());
        store(properties);
    }

    /** Ordner der letzten Datensicherung (vorbelegt im Dialog). */
    public synchronized Optional<String> backupDir() {
        return Optional.ofNullable(load().getProperty(BACKUP_DIR));
    }

    public synchronized void setBackupDir(String dir) {
        Properties properties = load();
        properties.setProperty(BACKUP_DIR, dir);
        store(properties);
    }

    private Properties load() {
        return file.load();
    }

    private void store(Properties properties) {
        file.store(properties);
    }
}
