package de.bankdesk.service.backup;

import de.bankdesk.AppHome;
import de.bankdesk.DatabaseMode;
import de.bankdesk.service.AppSettings;
import de.bankdesk.service.StatementArchive;
import de.bankdesk.service.StatementArchive.RestoredFile;
import de.bankdesk.service.backup.BackupTables.Table;
import lombok.extern.slf4j.Slf4j;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Service;

import javax.sql.DataSource;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.stream.Stream;

/**
 * Komplettsicherung in eine Datei und Zurückspielen (Feature 45, Format in {@code docs/datensicherung.md}). Gesichert
 * werden alle Tabellen als JSON samt Schemaversion und die Kontoauszüge; PINs und PSD2-Schlüssel stehen nur im
 * Schlüsselbund und gehören nicht dazu. Zurückspielen ersetzt den ganzen Datenbestand, danach muss BankDesk neu starten
 * (Hibernate hat IDs reserviert, die Oberfläche hält alte Daten).
 *
 * <p>Läuft im Hintergrund, nie im FX-Thread. Übergebene Passwörter werden überschrieben und nie geloggt.
 */
@Slf4j
@Service
public class BackupService {

    static final int REMINDER_DAYS = 30;
    private static final int SAFETY_COPIES = 3;
    private static final int SNAPSHOT = 6; // org.h2.engine.Constants.TRANSACTION_SNAPSHOT
    private static final DateTimeFormatter STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmmss");
    private static final DateTimeFormatter FILE_STAMP = DateTimeFormatter.ofPattern("yyyy-MM-dd_HHmm");

    private final DataSource dataSource;
    private final StatementArchive archive;
    private final AppSettings settings;
    private final Clock clock;
    private final String database;
    private final String appVersion;
    private final Path safetyDir;

    @Autowired
    public BackupService(DataSource dataSource, StatementArchive archive, AppSettings settings, Clock clock,
                         @Value("${bankdesk.db.name:bankdesk-test}") String database,
                         @Value("${bankdesk.version:Entwicklung}") String appVersion) {
        this(dataSource, archive, settings, clock, database, appVersion,
                AppHome.home().resolve("data").resolve("vor-wiederherstellung"));
    }

    BackupService(DataSource dataSource, StatementArchive archive, AppSettings settings, Clock clock, String database,
                  String appVersion, Path safetyDir) {
        this.dataSource = dataSource;
        this.archive = archive;
        this.settings = settings;
        this.clock = clock;
        this.database = database;
        this.appVersion = appVersion;
        this.safetyDir = safetyDir;
    }

    /**
     * Vorgeschlagene Datei im zuletzt benutzten Ordner, sonst im Benutzerordner, z. B.
     * {@code BankDesk-Sicherung_2026-12-31_1430.zip.enc}.
     */
    public Path defaultTarget(boolean encrypted) {
        Path dir = settings.backupDir().map(Path::of).filter(Files::isDirectory)
                .orElseGet(() -> Path.of(System.getProperty("user.home")));
        return dir.resolve("BankDesk-Sicherung_" + (production() ? "" : "Test_")
                + LocalDateTime.now(clock).format(FILE_STAMP) + (encrypted ? ".zip.enc" : ".zip"));
    }

    /**
     * Schreibt die Sicherung neben das Ziel, spielt sie probehalber in eine Datenbank im Arbeitsspeicher zurück und
     * verschiebt sie erst dann ans Ziel (eine vorhandene Datei wird ersetzt).
     *
     * @param password {@code null} = unverschlüsselt; wird überschrieben
     */
    public BackupResult create(Path target, char[] password) {
        Path temp = null;
        try {
            Path dir = target.toAbsolutePath().getParent();
            Files.createDirectories(dir);
            temp = Files.createTempFile(dir, ".bankdesk-sicherung", ".tmp");
            LocalDateTime now = LocalDateTime.now(clock).truncatedTo(ChronoUnit.SECONDS);
            int missing = write(temp, password, now);

            BackupReader.Contents contents = new BackupReader(temp, password).read();
            StagingDatabase.of(contents.manifest().schemaVersion(), contents.tables()).close();

            Files.move(temp, target, StandardCopyOption.REPLACE_EXISTING);
            settings.setLastBackup(database, now);
            settings.setBackupDir(dir.toString());
            BackupPreview preview = BackupPreview.of(contents.manifest());
            log.info("Datensicherung erstellt: {} Umsätze, {} Kontoauszüge ({} fehlen), verschlüsselt: {}",
                    preview.bookings(), preview.statements(), missing, password != null);
            return new BackupResult(target, Files.size(target), preview.bookings(), preview.statements(), missing);
        } catch (IOException | SQLException e) {
            logFailure("Sichern", e);
            throw new BackupException("Die Datensicherung ist fehlgeschlagen: " + e.getMessage(), e);
        } finally {
            wipe(password);
            deleteQuietly(temp);
        }
    }

    private int write(Path file, char[] password, LocalDateTime now) throws IOException, SQLException {
        String schemaVersion = Flyway.configure().dataSource(dataSource).load().info().current().getVersion().getVersion();
        try (BackupWriter writer = new BackupWriter(file, password); Connection connection = dataSource.getConnection()) {
            // alle Tabellen auf demselben Stand
            connection.setTransactionIsolation(SNAPSHOT);
            connection.setAutoCommit(false);
            Set<String> referenced;
            try {
                for (Table table : BackupTables.tables(connection)) {
                    writer.addTable(table.key(), BackupTables.export(connection, table));
                }
                referenced = statementPaths(connection);
            } finally {
                connection.rollback();
            }
            for (String path : archive.files()) {
                writer.addStatement(path, archive.resolve(path));
                referenced.remove(path);
            }
            writer.finish(schemaVersion, appVersion, now, database);
            return referenced.size();
        }
    }

    /** Muss für diese Datei ein Passwort eingegeben werden? */
    public boolean needsPassword(Path file) {
        try {
            return BackupReader.isEncrypted(file);
        } catch (IOException e) {
            throw new BackupException("Die Datei kann nicht gelesen werden: " + e.getMessage(), e);
        }
    }

    /**
     * Prüft eine Sicherung vollständig, auch dass sie sich auf den heutigen Stand bringen lässt; ändert nichts.
     *
     * @param password {@code null} ohne Verschlüsselung; wird überschrieben
     */
    public BackupPreview inspect(Path file, char[] password) {
        try {
            BackupReader.Contents contents = readForThisDatabase(new BackupReader(file, password));
            StagingDatabase.of(contents.manifest().schemaVersion(), contents.tables()).close();
            return BackupPreview.of(contents.manifest());
        } catch (IOException | SQLException e) {
            throw unreadable(e);
        } finally {
            wipe(password);
        }
    }

    /**
     * Ersetzt alle Daten durch die Sicherung. Der bisherige Stand liegt danach als verschlüsselte H2-Kopie unter
     * {@code data/vor-wiederherstellung}. Scheitert etwas, bleibt die Datenbank unverändert.
     *
     * @param password {@code null} ohne Verschlüsselung; wird überschrieben
     */
    public BackupPreview restore(Path file, char[] password) {
        List<String> created = new ArrayList<>();
        boolean done = false;
        try {
            BackupReader reader = new BackupReader(file, password);
            BackupReader.Contents contents = readForThisDatabase(reader);
            try (StagingDatabase staging = StagingDatabase.of(contents.manifest().schemaVersion(), contents.tables());
                 Connection live = dataSource.getConnection()) {
                safetyCopy(live);
                restoreStatements(reader, contents.manifest(), staging.connection(), created);
                List<Table> tables = BackupTables.tables(staging.connection());
                BackupTables.raiseSequences(staging.connection(), tables, live);
                replaceAll(staging.connection(), tables, live);
                done = true;
            }
            settings.setLastBackup(database, contents.manifest().createdAt());
            BackupPreview preview = BackupPreview.of(contents.manifest());
            log.info("Datensicherung vom {} zurückgespielt: {} Umsätze, {} Kontoauszüge.", preview.createdAt(),
                    preview.bookings(), preview.statements());
            return preview;
        } catch (IOException | SQLException e) {
            throw unreadable(e);
        } finally {
            wipe(password);
            if (!done) {
                created.forEach(archive::deleteQuietly);
            }
        }
    }

    /** Hinweis für die Statusleiste, wenn die letzte Sicherung fehlt oder zu alt ist; nur im Echtbetrieb mit Zugängen. */
    public Optional<String> reminder() {
        if (!production()) {
            return Optional.empty();
        }
        try (Connection connection = dataSource.getConnection(); Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT COUNT(*) FROM bank_access")) {
            if (!rows.next() || rows.getLong(1) == 0) {
                return Optional.empty();
            }
        } catch (SQLException e) {
            log.warn("Erinnerung an die Datensicherung nicht möglich", e);
            return Optional.empty();
        }
        Optional<LocalDateTime> last = settings.lastBackup(database);
        if (last.isEmpty()) {
            return Optional.of("Noch keine Datensicherung");
        }
        long days = ChronoUnit.DAYS.between(last.get().toLocalDate(), LocalDateTime.now(clock).toLocalDate());
        return days > REMINDER_DAYS ? Optional.of("Letzte Datensicherung vor " + days + " Tagen") : Optional.empty();
    }

    private boolean production() {
        return DatabaseMode.PRODUCTION.databaseName().equals(database);
    }

    private BackupReader.Contents readForThisDatabase(BackupReader reader) throws IOException {
        BackupReader.Contents contents = reader.read();
        if (!database.equals(contents.manifest().database())) {
            throw new BackupException(production()
                    ? "Die Sicherung enthält Testdaten und lässt sich nur im Testmodus zurückspielen."
                    : "Die Sicherung enthält echte Bankdaten und lässt sich nicht im Testmodus zurückspielen.");
        }
        return contents;
    }

    /** H2 kopiert die Datei, wie sie auf der Platte liegt, also weiter mit AES verschlüsselt (Masterpasswort). */
    private void safetyCopy(Connection live) throws SQLException, IOException {
        if (live.getMetaData().getURL().startsWith("jdbc:h2:mem:")) {
            return; // nur in Tests: ohne Datei gibt es nichts zu kopieren
        }
        Files.createDirectories(safetyDir);
        Path copy = safetyDir.resolve(database + "_" + LocalDateTime.now(clock).format(STAMP) + ".zip");
        try (Statement statement = live.createStatement()) {
            statement.execute("BACKUP TO '" + copy.toString().replace("'", "''") + "'");
        }
        List<Path> copies;
        try (Stream<Path> files = Files.list(safetyDir)) {
            copies = files.filter(f -> f.getFileName().toString().startsWith(database + "_"))
                    .sorted(Comparator.comparing((Path f) -> f.getFileName().toString()).reversed()).toList();
        }
        for (Path old : copies.subList(Math.min(SAFETY_COPIES, copies.size()), copies.size())) {
            deleteQuietly(old);
        }
    }

    /** Schreibt die PDFs ins Archiv, ohne vorhandene zu überschreiben; bei Namensgleichheit gilt der neue Pfad. */
    private void restoreStatements(BackupReader reader, BackupManifest manifest, Connection staging,
                                   List<String> created) throws IOException, SQLException {
        Map<String, String> renamed = new HashMap<>();
        reader.statements(manifest, (path, pdf, sha256) -> {
            RestoredFile restored = archive.restore(path, pdf, sha256);
            if (restored.created()) {
                created.add(restored.path());
            }
            if (!restored.path().equals(path)) {
                renamed.put(path, restored.path());
            }
        });
        try (PreparedStatement update = staging.prepareStatement(
                "UPDATE account_statement SET file_path = ? WHERE file_path = ?")) {
            for (Map.Entry<String, String> entry : renamed.entrySet()) {
                update.setString(1, entry.getValue());
                update.setString(2, entry.getKey());
                update.executeUpdate();
            }
        }
    }

    private static void replaceAll(Connection staging, List<Table> tables, Connection live) throws SQLException {
        live.setAutoCommit(false);
        try {
            for (Table table : tables.reversed()) {
                BackupTables.clear(live, table);
            }
            for (Table table : tables) {
                BackupTables.copy(staging, table, live);
            }
            live.commit();
        } catch (SQLException | RuntimeException e) {
            live.rollback();
            throw e;
        }
    }

    private static Set<String> statementPaths(Connection connection) throws SQLException {
        Set<String> paths = new HashSet<>();
        try (Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT file_path FROM account_statement")) {
            while (rows.next()) {
                paths.add(rows.getString(1));
            }
        }
        return paths;
    }

    /** Nur Art und SQL-Status: Meldungen von H2 können Werte einer Zeile enthalten. */
    private static void logFailure(String step, Exception e) {
        log.warn("{} fehlgeschlagen: {} {}", step, e.getClass().getName(),
                e instanceof SQLException sql ? sql.getSQLState() : "");
    }

    private static BackupException unreadable(Exception e) {
        logFailure("Zurückspielen oder Prüfen der Datensicherung", e);
        return new BackupException("Die Sicherung konnte nicht zurückgespielt werden: " + e.getMessage(), e);
    }

    private static void wipe(char[] password) {
        if (password != null) {
            Arrays.fill(password, '\0');
        }
    }

    private static void deleteQuietly(Path file) {
        if (file != null) {
            try {
                Files.deleteIfExists(file);
            } catch (IOException e) {
                log.warn("Datei der Datensicherung konnte nicht gelöscht werden", e);
            }
        }
    }
}
