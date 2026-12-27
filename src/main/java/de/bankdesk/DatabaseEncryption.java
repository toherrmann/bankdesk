package de.bankdesk;

import lombok.experimental.UtilityClass;
import lombok.extern.slf4j.Slf4j;
import org.h2.tools.ChangeFileEncryption;

import java.io.IOException;
import java.io.UncheckedIOException;
import java.nio.channels.FileChannel;
import java.nio.channels.FileLock;
import java.nio.channels.OverlappingFileLockException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.nio.file.StandardOpenOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.util.Arrays;
import java.util.Comparator;
import java.util.Properties;
import java.util.stream.Stream;

/**
 * Stellt eine unverschlüsselte H2-Datei einmalig auf {@code CIPHER=AES} um (Feature 38), bevor Spring startet.
 * Das Original bleibt unberührt, bis eine verschlüsselte Kopie im Arbeitsordner mit dem Masterpasswort geöffnet
 * werden konnte; erst dann ersetzt sie das Original. Ein falsches Masterpasswort fällt dabei auf (SQLState 28000,
 * {@link MasterPassword#isWrongPassword}), das Original bleibt dann unverschlüsselt.
 */
@Slf4j
@UtilityClass
public class DatabaseEncryption {

    /** Benutzer der Datenbank; muss zu {@code spring.datasource.username} in application.yaml passen. */
    static final String USER = "bankdesk";

    /** Muss die Datei des Modus noch verschlüsselt werden? Fehlt sie, legt H2 sie gleich verschlüsselt an. */
    public static boolean needsEncryption(Path dataDir, DatabaseMode mode) {
        Path file = dataDir.resolve(mode.fileName());
        try {
            return Files.isRegularFile(file) && Files.size(file) > 0 && !DatabaseKey.isEncrypted(file);
        } catch (IOException e) {
            throw new UncheckedIOException("Datenbankdatei konnte nicht gelesen werden.", e);
        }
    }

    /**
     * Verschlüsselt die Datei des Modus, falls nötig.
     *
     * @return {@code true}, wenn jetzt umgestellt wurde
     */
    public static boolean encryptIfNeeded(Path dataDir, DatabaseMode mode, char[] masterPassword) throws SQLException {
        if (!needsEncryption(dataDir, mode)) {
            return false;
        }
        Path original = dataDir.resolve(mode.fileName());
        Path work = dataDir.resolve(".verschluesseln-" + mode.databaseName());
        char[] filePassword = DatabaseKey.filePassword(masterPassword, mode);
        try {
            deleteRecursively(work);
            Files.createDirectories(work);
            Path copy = work.resolve(mode.fileName());
            copyLocked(original, copy);

            ChangeFileEncryption.execute(work.toString(), mode.databaseName(), "AES", null, filePassword, true);
            verify(work.resolve(mode.databaseName()), mode, masterPassword);

            Files.move(copy, original, StandardCopyOption.REPLACE_EXISTING, StandardCopyOption.ATOMIC_MOVE);
            // Die Trace-Datei kann SQL mit Daten im Klartext enthalten.
            Files.deleteIfExists(dataDir.resolve(mode.databaseName() + ".trace.db"));
            log.info("Datenbank {} verschlüsselt.", mode.databaseName());
            return true;
        } catch (IOException e) {
            throw new UncheckedIOException(e.getMessage() == null ? "Die Datenbank konnte nicht verschlüsselt werden."
                    : e.getMessage(), e);
        } finally {
            Arrays.fill(filePassword, '\0');
            try {
                deleteRecursively(work);
            } catch (IOException e) {
                log.warn("Arbeitsordner der Verschlüsselung konnte nicht gelöscht werden.", e);
            }
        }
    }

    /**
     * Kopiert die Datei unter einer Sperre: Läuft BankDesk (oder ein anderes Werkzeug) schon auf dieser
     * Datenbank, sperrt H2 die Datei, und die Umstellung bricht ab. Gelesen wird über denselben Kanal, weil
     * Sperren unter Windows auch das Lesen über andere Kanäle verhindern.
     */
    private static void copyLocked(Path original, Path copy) throws IOException {
        try (FileChannel in = FileChannel.open(original, StandardOpenOption.READ, StandardOpenOption.WRITE);
             FileLock lock = tryLock(in)) {
            try (FileChannel out = FileChannel.open(copy, StandardOpenOption.CREATE_NEW, StandardOpenOption.WRITE)) {
                long size = in.size();
                for (long position = 0; position < size; ) {
                    position += in.transferTo(position, size - position, out);
                }
                out.force(true);
            }
        }
    }

    private static FileLock tryLock(FileChannel channel) throws IOException {
        FileLock lock;
        try {
            lock = channel.tryLock();
        } catch (OverlappingFileLockException e) {
            lock = null; // im selben Programm schon geöffnet
        }
        if (lock == null) {
            throw new IOException("Die Datenbank ist gerade geöffnet (läuft BankDesk schon?) und wurde nicht verschlüsselt.");
        }
        return lock;
    }

    /** Öffnet die verschlüsselte Kopie; prüft damit Dateischlüssel und Masterpasswort. */
    private static void verify(Path database, DatabaseMode mode, char[] masterPassword) throws SQLException {
        Properties properties = new Properties();
        properties.setProperty("user", USER);
        char[] password = DatabaseKey.jdbcPassword(masterPassword, mode);
        // H2 nimmt das Passwort auch als char[] (ohne String im Speicher).
        properties.put("password", password);
        try (Connection connection = DriverManager.getConnection(
                "jdbc:h2:file:" + database.toAbsolutePath() + ";CIPHER=AES;IFEXISTS=TRUE", properties);
             Statement statement = connection.createStatement()) {
            statement.execute("SELECT COUNT(*) FROM INFORMATION_SCHEMA.TABLES");
        } finally {
            Arrays.fill(password, '\0');
        }
    }

    private static void deleteRecursively(Path dir) throws IOException {
        if (!Files.exists(dir)) {
            return;
        }
        try (Stream<Path> paths = Files.walk(dir)) {
            for (Path path : paths.sorted(Comparator.reverseOrder()).toList()) {
                Files.delete(path);
            }
        }
    }
}
