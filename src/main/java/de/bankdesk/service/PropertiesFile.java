package de.bankdesk.service;

import lombok.extern.slf4j.Slf4j;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.Properties;

/**
 * Eine Properties-Datei im Datenordner ({@link AppSettings}, {@code ui/UiState}). Lesefehler gelten als leere Datei
 * (es gelten die Vorgaben), geschrieben wird über eine temporäre Datei und Verschieben, damit nie eine halbe Datei
 * liegen bleibt. Fehler beim Schreiben werden nur geloggt.
 */
@Slf4j
public final class PropertiesFile {

    private final Path file;
    private final String comment;

    public PropertiesFile(Path file, String comment) {
        this.file = file;
        this.comment = comment;
    }

    public Path path() {
        return file;
    }

    public Properties load() {
        Properties properties = new Properties();
        if (Files.isRegularFile(file)) {
            try (InputStream in = Files.newInputStream(file)) {
                properties.load(in);
            } catch (IOException | IllegalArgumentException e) {
                log.warn("{} nicht lesbar, es gelten die Vorgaben", file.getFileName(), e);
                properties.clear();
            }
        }
        return properties;
    }

    public void store(Properties properties) {
        try {
            Path dir = file.toAbsolutePath().getParent();
            Files.createDirectories(dir);
            Path temp = Files.createTempFile(dir, file.getFileName().toString(), ".tmp");
            try (OutputStream out = Files.newOutputStream(temp)) {
                properties.store(out, comment);
            }
            Files.move(temp, file, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) {
            log.warn("{} nicht gespeichert", file.getFileName(), e);
        }
    }
}
