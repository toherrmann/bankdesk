package de.bankdesk.service.backup;

import de.bankdesk.service.backup.BackupTables.Table;
import org.flywaydb.core.Flyway;
import org.flywaydb.core.api.MigrationVersion;
import tools.jackson.databind.JsonNode;

import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.List;
import java.util.Map;
import java.util.UUID;

/**
 * Datenbank im Arbeitsspeicher, die eine Sicherung aufnimmt: Flyway baut das Schema der Sicherung auf, die Zeilen
 * werden eingefügt, dann bringen dieselben Migrationen wie im Betrieb die Daten auf den aktuellen Stand. Deshalb lassen
 * sich auch alte Sicherungen zurückspielen, solange keine Migration geändert oder gelöscht wird. Lebt nur, solange
 * {@link #connection()} offen ist; nichts davon landet auf der Platte.
 */
final class StagingDatabase implements AutoCloseable {

    private static final String USER = "sa";

    private final Connection connection;

    private StagingDatabase(Connection connection) {
        this.connection = connection;
    }

    /** @param tables JSON je Tabelle (Name klein geschrieben) */
    static StagingDatabase of(String schemaVersion, Map<String, JsonNode> tables) throws SQLException {
        String url = "jdbc:h2:mem:sicherung-" + UUID.randomUUID();
        Connection connection = DriverManager.getConnection(url, USER, "");
        try {
            MigrationVersion version = MigrationVersion.fromVersion(schemaVersion);
            Flyway latest = Flyway.configure().dataSource(url, USER, "").load();
            var migrations = latest.info().all();
            if (version.compareTo(migrations[migrations.length - 1].getVersion()) > 0) {
                throw BackupManifest.newerVersion();
            }
            Flyway.configure().dataSource(url, USER, "").target(version).load().migrate();

            List<Table> expected = BackupTables.tables(connection);
            for (Table table : expected) {
                JsonNode json = tables.get(table.key());
                if (json == null) {
                    throw new BackupException("Tabelle „" + table.key() + "“ fehlt in der Sicherung.");
                }
                BackupTables.load(connection, table, json);
            }
            if (tables.size() != expected.size()) {
                throw new BackupException("Die Sicherung enthält unbekannte Tabellen.");
            }
            // Migrationen dürfen neue Zeilen über die Sequenzen anlegen
            BackupTables.raiseSequences(connection, expected, connection);
            latest.migrate();
            return new StagingDatabase(connection);
        } catch (SQLException | RuntimeException e) {
            connection.close();
            throw e;
        }
    }

    Connection connection() {
        return connection;
    }

    @Override
    public void close() throws SQLException {
        connection.close();
    }
}
