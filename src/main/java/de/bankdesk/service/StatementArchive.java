package de.bankdesk.service;

import de.bankdesk.bank.StatementData;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;

/**
 * Archivordner der Kontoauszüge: {@code <IBAN>/<Jahr>/Kontoauszug_<IBAN>_<Jahr>-<Nr>.pdf}. Dateien werden über eine
 * temporäre Datei geschrieben und dann verschoben, damit nie eine halbe PDF liegen bleibt, und nie überschrieben.
 * Der Ordner hängt am Datenbankmodus ({@code data/bankdesk-kontoauszuege} bzw. im Testmodus
 * {@code data/bankdesk-test-kontoauszuege}), damit sich Test- und echte Auszüge nie mischen.
 */
@Component
@Slf4j
public class StatementArchive {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ISO_LOCAL_DATE;

    private final Path root;

    public StatementArchive(@Value("${bankdesk.statements.dir:${bankdesk.home:.}/data/${bankdesk.db.name:bankdesk-test}-kontoauszuege}")
                            String dir) {
        this.root = Path.of(dir).toAbsolutePath().normalize();
    }

    public Path root() {
        return root;
    }

    /** Ordner eines Kontos (muss nicht existieren). */
    public Path accountDir(String iban) {
        return root.resolve(iban);
    }

    /**
     * Schreibt den Auszug und liefert den Pfad relativ zum Archivordner (mit {@code /}).
     *
     * @param fetchedOn Abrufdatum, für den Namen von Auszügen ohne Nummer und Zeitraum
     */
    public String store(String iban, StatementData statement, String sha256, LocalDate fetchedOn) {
        int year = statement.year() != null ? statement.year()
                : statement.endDate() != null ? statement.endDate().getYear() : fetchedOn.getYear();
        String base = "Kontoauszug_" + iban + "_" + suffix(statement, sha256, fetchedOn);
        try {
            Path dir = root.resolve(iban).resolve(Integer.toString(year));
            Files.createDirectories(dir);
            Path target = dir.resolve(base + ".pdf");
            if (Files.exists(target)) {
                // anderer Inhalt unter demselben Namen (z. B. korrigierter Auszug): nie überschreiben
                target = dir.resolve(base + "_" + sha256.substring(0, 8) + ".pdf");
            }
            Path temp = Files.createTempFile(dir, ".kontoauszug", ".tmp");
            try {
                Files.write(temp, statement.pdf());
                try {
                    Files.move(temp, target, StandardCopyOption.ATOMIC_MOVE);
                } catch (AtomicMoveNotSupportedException e) {
                    Files.move(temp, target);
                }
            } finally {
                Files.deleteIfExists(temp);
            }
            return root.relativize(target).toString().replace('\\', '/');
        } catch (IOException e) {
            throw new UncheckedIOException("Kontoauszug konnte nicht im Archivordner gespeichert werden: "
                    + e.getMessage(), e);
        }
    }

    /** Absoluter Pfad zu einem gespeicherten Auszug. */
    public Path resolve(String relativePath) {
        Path path = root.resolve(relativePath).normalize();
        if (!path.startsWith(root)) {
            throw new IllegalArgumentException("Pfad liegt außerhalb des Archivordners.");
        }
        return path;
    }

    /** Entfernt eine gerade geschriebene Datei wieder (Speichern in der Datenbank gescheitert). */
    void deleteQuietly(String relativePath) {
        try {
            Files.deleteIfExists(resolve(relativePath));
        } catch (IOException | RuntimeException e) {
            log.warn("Kontoauszug-Datei konnte nicht wieder entfernt werden: {}", e.getMessage());
        }
    }

    private static String suffix(StatementData statement, String sha256, LocalDate fetchedOn) {
        if (statement.year() != null && statement.number() != null) {
            return statement.year() + "-" + String.format("%03d", statement.number());
        }
        if (statement.startDate() != null && statement.endDate() != null) {
            return statement.startDate().format(DAY) + "_" + statement.endDate().format(DAY);
        }
        return fetchedOn.format(DAY) + "_" + sha256.substring(0, 8);
    }
}
