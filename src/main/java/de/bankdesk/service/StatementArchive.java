package de.bankdesk.service;

import de.bankdesk.bank.StatementData;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.UncheckedIOException;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.LinkOption;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.security.DigestOutputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.HexFormat;
import java.util.List;
import java.util.stream.Stream;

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

    /** Ergebnis von {@link #restore}: tatsächlicher Pfad und ob die Datei neu geschrieben wurde. */
    public record RestoredFile(String path, boolean created) {
    }

    /** Alle PDFs im Archiv als relative Pfade mit {@code /}, auch die gelöschter Konten (Datensicherung). */
    public List<String> files() throws IOException {
        if (!Files.isDirectory(root)) {
            return List.of();
        }
        try (Stream<Path> paths = Files.walk(root)) {
            return paths.filter(path -> Files.isRegularFile(path, LinkOption.NOFOLLOW_LINKS))
                    .map(path -> root.relativize(path).toString().replace('\\', '/'))
                    .filter(path -> path.endsWith(".pdf")).sorted().toList();
        }
    }

    /**
     * Schreibt einen Auszug aus einer Datensicherung. Liegt er schon da, bleibt er; steht unter dem Namen etwas
     * anderes, bekommt er den Hash-Zusatz (nie überschreiben).
     */
    public RestoredFile restore(String relativePath, InputStream pdf, String sha256) throws IOException {
        Path target = resolve(relativePath);
        Path dir = target.getParent();
        Files.createDirectories(dir);
        Path temp = Files.createTempFile(dir, ".kontoauszug", ".tmp");
        try {
            Files.copy(pdf, temp, StandardCopyOption.REPLACE_EXISTING);
            if (!sha256(temp).equals(sha256)) {
                throw new IOException("Ein Kontoauszug der Sicherung ist beschädigt.");
            }
            if (Files.exists(target) && !sha256(target).equals(sha256)) {
                String name = target.getFileName().toString();
                String base = name.endsWith(".pdf") ? name.substring(0, name.length() - ".pdf".length()) : name;
                target = dir.resolve(base + "_" + sha256.substring(0, 8) + ".pdf");
            }
            boolean create = !Files.exists(target);
            if (create) {
                Files.move(temp, target);
            } else if (!sha256(target).equals(sha256)) {
                throw new IOException("Im Archivordner liegt schon eine andere Datei mit dem Namen "
                        + target.getFileName() + ".");
            }
            return new RestoredFile(root.relativize(target).toString().replace('\\', '/'), create);
        } finally {
            Files.deleteIfExists(temp);
        }
    }

    private static String sha256(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            MessageDigest digest = MessageDigest.getInstance("SHA-256");
            in.transferTo(new DigestOutputStream(OutputStream.nullOutputStream(), digest));
            return HexFormat.of().formatHex(digest.digest());
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Entfernt eine gerade geschriebene Datei wieder (Speichern in der Datenbank gescheitert). */
    public void deleteQuietly(String relativePath) {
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
