package de.bankdesk.service.backup;

import de.bankdesk.DatabaseKey;
import de.bankdesk.DatabaseMode;
import de.bankdesk.service.AppSettings;
import de.bankdesk.service.StatementArchive;
import org.flywaydb.core.Flyway;
import org.h2.jdbcx.JdbcConnectionPool;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.SQLException;
import java.sql.Statement;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDateTime;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.function.UnaryOperator;
import java.util.stream.Stream;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Sichern und Zurückspielen über echte H2-Datenbanken mit dem Schema aus Flyway. */
class BackupServiceTest {

    private static final String PDF = "DE02120300000000202051/2026/Kontoauszug_1.pdf";
    private static final String PASSWORD = "Sicherung-Ä1";
    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-31T14:30:00Z"), ZoneOffset.UTC);

    @TempDir private Path dir;
    private final List<JdbcConnectionPool> pools = new ArrayList<>();
    private AppSettings settings;

    @BeforeEach
    void setUp() {
        settings = new AppSettings(dir.resolve("settings.properties"));
    }

    @AfterEach
    void close() {
        pools.forEach(JdbcConnectionPool::dispose);
    }

    @Test
    void rundlaufMitJederTabelleIstVerlustfrei() throws Exception {
        JdbcConnectionPool source = filled();
        Map<String, String> before = dump(source);
        // Eine neue Tabelle braucht eine Zeile in einer eigenen Testdatei, sonst ist sie hier nicht geprüft.
        assertThat(before).allSatisfy((table, json) -> assertThat(json).as(table).contains("{\"").contains("\n{"));
        Path file = dir.resolve("s.zip.enc");

        BackupResult result = service(source, archive("quelle", "PDF-Inhalt")).create(file, PASSWORD.toCharArray());

        assertThat(result.bookings()).isEqualTo(2);
        assertThat(result.statements()).isEqualTo(1);
        assertThat(result.missingStatements()).isZero();
        assertThat(new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1)).startsWith("Salted__")
                .doesNotContain("manifest.json").doesNotContain("DE02120300000000202051");

        JdbcConnectionPool target = database(null);
        BackupPreview restored = service(target, archive("ziel", null)).restore(file, PASSWORD.toCharArray());

        assertThat(dump(target)).isEqualTo(before);
        assertThat(restored.accounts()).isEqualTo(1);
        assertThat(dir.resolve("ziel").resolve(PDF)).hasContent("PDF-Inhalt");
        assertThat(settings.lastBackup("bankdesk")).contains(LocalDateTime.of(2026, 12, 31, 14, 30));
    }

    @Test
    void ersetztVorhandeneDatenUndVergibtKeineDoppeltenIds() throws Exception {
        Path file = dir.resolve("s.zip");
        service(filled(), archive("quelle", "PDF-Inhalt")).create(file, null);
        JdbcConnectionPool target = filled();
        execute(target, "UPDATE account SET name = 'geändert'", "DELETE FROM booking_entry WHERE id = 120",
                "INSERT INTO bank_access (id, name) VALUES (77, 'zu viel')");

        service(target, archive("ziel", null)).restore(file, null);

        assertThat(number(target, "SELECT COUNT(*) FROM bank_access")).isEqualTo(2);
        assertThat(number(target, "SELECT COUNT(*) FROM account WHERE name = 'Girokonto'")).isEqualTo(1);
        // Hibernate vergibt zu einem Sequenzwert die IDs bis 50 darunter
        assertThat(number(target, "SELECT NEXT VALUE FOR booking_entry_seq")).isGreaterThan(121 + 50);
    }

    @Test
    void alteSchemaversionLaeuftDurchDieMigrationen() throws Exception {
        JdbcConnectionPool old = database("16");
        execute(old, "INSERT INTO ledger_rule (id, position, field, operator, pattern, direction, ledger_account_number, enabled) "
                + "VALUES (1, 0, 'PURPOSE', 'CONTAINS', 'miete', 'ALL', '4210', TRUE)");
        Path file = dir.resolve("alt.zip");
        service(old, archive("quelle", null)).create(file, null);
        JdbcConnectionPool target = database(null);

        service(target, archive("ziel", null)).restore(file, null);

        assertThat(number(target, "SELECT COUNT(*) FROM ledger_rule_condition WHERE rule_id = 1 AND pattern = 'miete'"))
                .isEqualTo(1);
    }

    /**
     * Sichert die Zukunft: Diese Dateien sind mit Formatversion 1 und Schema 22 entstanden und müssen sich mit jeder
     * späteren Version zurückspielen lassen. Nie neu erzeugen oder löschen, sondern bei neuem Format weitere ergänzen.
     */
    @Test
    void referenzdateienLassenSichZurueckspielen() throws Exception {
        for (String name : List.of("referenz-v1-schema22.zip", "referenz-v1-schema22.zip.enc")) {
            Path file = dir.resolve(name);
            try (InputStream in = getClass().getResourceAsStream("/backup/" + name)) {
                Files.copy(in, file);
            }
            JdbcConnectionPool target = database(null);

            service(target, archive("ziel-" + name, null)).restore(file, name.endsWith(".enc") ? PASSWORD.toCharArray() : null);

            assertThat(number(target, "SELECT COUNT(*) FROM booking_entry WHERE amount = -12.50 "
                    + "AND purpose LIKE '%€ 🙂' AND counterparty = 'Schreibwaren Größe & Söhne'")).isEqualTo(1);
            assertThat(number(target, "SELECT COUNT(*) FROM ledger_rule_condition")).isEqualTo(2);
            assertThat(number(target, "SELECT COUNT(*) FROM account_statement WHERE receipt = X'00FF10'")).isEqualTo(1);
            assertThat(dir.resolve("ziel-" + name).resolve(PDF)).hasContent("PDF-Inhalt");
        }
    }

    /** Nur zum einmaligen Anlegen einer neuen Referenzdatei. */
    @Test
    @EnabledIfEnvironmentVariable(named = "BANKDESK_WRITE_BACKUP_REFERENCE", matches = "true")
    void referenzdateienErzeugen() throws Exception {
        BackupService service = service(filled(), archive("quelle", "PDF-Inhalt"));
        Path resources = Path.of("src/test/resources/backup");
        service.create(resources.resolve("referenz-v1-schema22.zip"), null);
        service.create(resources.resolve("referenz-v1-schema22.zip.enc"), PASSWORD.toCharArray());
    }

    @Test
    void falschesOderFehlendesPasswort() throws Exception {
        Path file = dir.resolve("s.zip.enc");
        BackupService service = service(filled(), archive("quelle", null));
        service.create(file, PASSWORD.toCharArray());

        assertThat(service.needsPassword(file)).isTrue();
        assertThatThrownBy(() -> service.inspect(file, "falsch".toCharArray()))
                .isInstanceOf(BackupException.WrongPassword.class);
        assertThatThrownBy(() -> service.inspect(file, null)).isInstanceOf(BackupException.WrongPassword.class);
        char[] password = PASSWORD.toCharArray();
        assertThat(service.inspect(file, password).bookings()).isEqualTo(2);
        assertThat(password).containsOnly('\0');
    }

    @Test
    void veraenderteUndUnpassendeDateienWerdenAbgelehnt() throws Exception {
        JdbcConnectionPool source = filled();
        Map<String, String> before = dump(source);
        BackupService service = service(source, archive("quelle", "PDF-Inhalt"));
        Path file = dir.resolve("s.zip");
        service.create(file, null);

        assertRejected(service, rewrite(file, "daten/account.json", s -> s.replace("1234.50", "9999.50")), "beschädigt");
        assertRejected(service, rewrite(file, "daten/account.json", s -> null), "beschädigt");
        assertRejected(service, rewrite(file, "manifest.json", s -> null), "Inhaltsverzeichnis");
        assertRejected(service, rewrite(file, "manifest.json", s -> s.replaceAll("\"formatVersion\" : 1", "\"formatVersion\" : 2")),
                "zuerst BankDesk aktualisieren");
        assertRejected(service, rewrite(file, "manifest.json", s -> s.replaceAll("\"schemaVersion\" : \"\\d+\"", "\"schemaVersion\" : \"9999\"")),
                "zuerst BankDesk aktualisieren");
        assertRejected(service, rewrite(file, "manifest.json", s -> s.replace("\"bankdesk\"", "\"bankdesk-test\"")), "Testdaten");
        Path text = Files.writeString(dir.resolve("x.txt"), "irgendwas");
        assertRejected(service, text, "keine BankDesk-Sicherung");
        Path evil = dir.resolve("evil.zip");
        try (ZipOutputStream zip = new ZipOutputStream(Files.newOutputStream(evil))) {
            zip.putNextEntry(new ZipEntry("kontoauszuege/../../boese.pdf"));
        }
        assertRejected(service, evil, "unzulässigen Dateipfad");
        byte[] all = Files.readAllBytes(file);
        assertRejected(service, Files.write(dir.resolve("halb.zip"), java.util.Arrays.copyOf(all, all.length / 2)), "beschädigt");

        assertThat(dump(source)).isEqualTo(before);
    }

    @Test
    void unbekannteManifestFelderStoerenNicht() throws Exception {
        BackupService service = service(filled(), archive("quelle", null));
        Path file = dir.resolve("s.zip");
        service.create(file, null);

        Path newer = rewrite(file, "manifest.json", s -> s.replaceFirst("\\{", "{\"neuesFeld\": 1,"));

        assertThat(service.inspect(newer, null).bookings()).isEqualTo(2);
    }

    @Test
    void fehlerBeimEinfuegenLaesstDenAltenStand() throws Exception {
        Path file = dir.resolve("s.zip");
        service(filled(), archive("quelle", "PDF-Inhalt")).create(file, null);
        JdbcConnectionPool target = filled();
        execute(target, "UPDATE account SET name = 'bisher'",
                "ALTER TABLE amazon_order_item ADD CONSTRAINT stoert CHECK (quantity <> 2) NOCHECK");
        Map<String, String> before = dump(target);

        assertThatThrownBy(() -> service(target, archive("ziel", null)).restore(file, null))
                .isInstanceOf(BackupException.class);

        assertThat(dump(target)).isEqualTo(before);
        assertThat(dir.resolve("ziel").resolve(PDF)).doesNotExist();
    }

    @Test
    void vorhandenerAuszugMitAnderemInhaltBleibt() throws Exception {
        Path file = dir.resolve("s.zip");
        service(filled(), archive("quelle", "PDF-Inhalt")).create(file, null);
        JdbcConnectionPool target = database(null);

        service(target, archive("ziel", "anderer Inhalt")).restore(file, null);

        assertThat(dir.resolve("ziel").resolve(PDF)).hasContent("anderer Inhalt");
        try (Connection c = target.getConnection(); Statement s = c.createStatement();
             var rows = s.executeQuery("SELECT file_path FROM account_statement")) {
            rows.next();
            assertThat(rows.getString(1)).matches("DE02120300000000202051/2026/Kontoauszug_1_[0-9a-f]{8}\\.pdf");
            assertThat(dir.resolve("ziel").resolve(rows.getString(1))).hasContent("PDF-Inhalt");
        }
    }

    @Test
    void fehlendePdfWirdGemeldet() throws Exception {
        BackupResult result = service(filled(), archive("leer", null)).create(dir.resolve("s.zip"), null);

        assertThat(result.missingStatements()).isEqualTo(1);
    }

    @Test
    void sicherheitskopieBleibtVerschluesseltUndLaesstSichOeffnen() throws Exception {
        Path file = dir.resolve("s.zip");
        service(filled(), archive("quelle", null)).create(file, null);
        char[] master = "masterpasswort".toCharArray();
        JdbcConnectionPool live = pool("jdbc:h2:file:" + dir.resolve("data/bankdesk") + ";CIPHER=AES",
                new String(DatabaseKey.jdbcPassword(master, DatabaseMode.PRODUCTION)));
        Flyway.configure().dataSource(live).load().migrate();
        execute(live, "INSERT INTO bank_access (id, name) VALUES (5, 'vorher')");

        service(live, archive("ziel", null)).restore(file, null);

        assertThat(number(live, "SELECT COUNT(*) FROM booking_entry")).isEqualTo(2);
        Path copy;
        try (Stream<Path> copies = Files.list(dir.resolve("vorher"))) {
            copy = copies.findFirst().orElseThrow();
        }
        Path unpacked = Files.createDirectory(dir.resolve("kopie")).resolve("bankdesk.mv.db");
        try (ZipInputStream zip = new ZipInputStream(Files.newInputStream(copy))) {
            assertThat(zip.getNextEntry()).isNotNull();
            Files.copy(zip, unpacked, StandardCopyOption.REPLACE_EXISTING);
        }
        assertThat(DatabaseKey.isEncrypted(unpacked)).isTrue();
        try (Connection c = DriverManager.getConnection("jdbc:h2:file:" + dir.resolve("kopie/bankdesk") + ";CIPHER=AES",
                "sa", new String(DatabaseKey.jdbcPassword(master, DatabaseMode.PRODUCTION)));
             Statement s = c.createStatement(); var rows = s.executeQuery("SELECT name FROM bank_access")) {
            rows.next();
            assertThat(rows.getString(1)).isEqualTo("vorher");
        }
    }

    @Test
    void erinnerung() throws Exception {
        BackupService empty = service(database(null), archive("a", null));
        BackupService service = service(filled(), archive("a", null));

        assertThat(empty.reminder()).isEmpty();
        assertThat(service.reminder()).contains("Noch keine Datensicherung");
        settings.setLastBackup("bankdesk", LocalDateTime.of(2026, 12, 1, 12, 0));
        assertThat(service.reminder()).isEmpty();
        settings.setLastBackup("bankdesk", LocalDateTime.of(2026, 11, 30, 12, 0));
        assertThat(service.reminder()).contains("Letzte Datensicherung vor 31 Tagen");
    }

    private static void assertRejected(BackupService service, Path file, String message) {
        assertThatThrownBy(() -> service.restore(file, null)).isInstanceOf(BackupException.class)
                .hasMessageContaining(message);
    }

    /** Kopie des ZIP mit geändertem ({@code null} = entferntem) Eintrag. */
    private Path rewrite(Path file, String name, UnaryOperator<String> change) throws IOException {
        Path copy = Files.createTempFile(dir, "neu", ".zip");
        try (ZipInputStream in = new ZipInputStream(Files.newInputStream(file));
             ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(copy))) {
            for (ZipEntry entry = in.getNextEntry(); entry != null; entry = in.getNextEntry()) {
                byte[] content = in.readAllBytes();
                if (entry.getName().equals(name)) {
                    String original = new String(content, StandardCharsets.UTF_8);
                    String changed = change.apply(original);
                    assertThat(changed).isNotEqualTo(original);
                    if (changed == null) {
                        continue;
                    }
                    content = changed.getBytes(StandardCharsets.UTF_8);
                }
                out.putNextEntry(new ZipEntry(entry.getName()));
                out.write(content);
            }
        }
        return copy;
    }

    private BackupService service(JdbcConnectionPool database, StatementArchive archive) {
        return new BackupService(database, archive, settings, CLOCK, "bankdesk", "1.3.0", dir.resolve("vorher"));
    }

    private StatementArchive archive(String name, String pdf) throws IOException {
        Path root = dir.resolve(name);
        if (pdf != null) {
            Files.createDirectories(root.resolve(PDF).getParent());
            Files.writeString(root.resolve(PDF), pdf);
        }
        return new StatementArchive(root.toString());
    }

    private JdbcConnectionPool filled() throws SQLException, IOException {
        JdbcConnectionPool pool = database("22");
        try (InputStream sql = getClass().getResourceAsStream("/backup/schema22.sql")) {
            execute(pool, new String(sql.readAllBytes(), StandardCharsets.UTF_8));
        }
        Flyway.configure().dataSource(pool).load().migrate();
        return pool;
    }

    /** @param version Schemaversion oder {@code null} für die neueste */
    private JdbcConnectionPool database(String version) {
        JdbcConnectionPool pool = pool("jdbc:h2:mem:" + UUID.randomUUID() + ";DB_CLOSE_DELAY=-1", "");
        Flyway.configure().dataSource(pool).target(version == null ? "latest" : version).load().migrate();
        return pool;
    }

    private JdbcConnectionPool pool(String url, String password) {
        JdbcConnectionPool pool = JdbcConnectionPool.create(url, "sa", password);
        pools.add(pool);
        return pool;
    }

    private static void execute(JdbcConnectionPool pool, String... statements) throws SQLException {
        try (Connection connection = pool.getConnection(); Statement statement = connection.createStatement()) {
            for (String sql : statements) {
                statement.execute(sql);
            }
        }
    }

    private static long number(JdbcConnectionPool pool, String sql) throws SQLException {
        try (Connection connection = pool.getConnection(); Statement statement = connection.createStatement();
             var rows = statement.executeQuery(sql)) {
            rows.next();
            return rows.getLong(1);
        }
    }

    private static Map<String, String> dump(JdbcConnectionPool pool) throws SQLException {
        Map<String, String> result = new LinkedHashMap<>();
        try (Connection connection = pool.getConnection()) {
            for (BackupTables.Table table : BackupTables.tables(connection)) {
                result.put(table.key(), new String(BackupTables.export(connection, table).json(), StandardCharsets.UTF_8));
            }
        }
        return result;
    }
}
