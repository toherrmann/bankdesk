package de.bankdesk;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.Connection;
import java.sql.DriverManager;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Statement;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.catchThrowable;

/** Umstellung einer unverschlüsselten Datenbank auf AES (Feature 38). Testdaten sind erfunden. */
class DatabaseEncryptionTest {

    private static final DatabaseMode MODE = DatabaseMode.TEST;
    private static final String MASTER = "richtig 123";
    private static final String MARKER = "Erika Mustermann Klartextmarker";

    @Test
    void verschluesseltVorhandeneDatenbankUndBehaeltDaten(@TempDir Path dir) throws Exception {
        createPlainDatabase(dir);
        Files.writeString(dir.resolve(MODE.databaseName() + ".trace.db"), "SELECT '" + MARKER + "'");
        assertThat(fileContains(dir, MARKER)).isTrue();

        boolean encrypted = DatabaseEncryption.encryptIfNeeded(dir, MODE, MASTER.toCharArray());

        assertThat(encrypted).isTrue();
        assertThat(DatabaseKey.isEncrypted(dir.resolve(MODE.fileName()))).isTrue();
        assertThat(fileContains(dir, MARKER)).isFalse();
        assertThat(readMarker(dir)).isEqualTo(MARKER);
        assertThat(dir.resolve(MODE.databaseName() + ".trace.db")).doesNotExist();
        assertThat(dir.resolve(".verschluesseln-" + MODE.databaseName())).doesNotExist();
        assertThat(DatabaseEncryption.needsEncryption(dir, MODE)).isFalse();
    }

    @Test
    void zweiterStartStelltNichtsMehrUm(@TempDir Path dir) throws Exception {
        createPlainDatabase(dir);
        DatabaseEncryption.encryptIfNeeded(dir, MODE, MASTER.toCharArray());
        byte[] before = Files.readAllBytes(dir.resolve(MODE.fileName()));

        assertThat(DatabaseEncryption.encryptIfNeeded(dir, MODE, MASTER.toCharArray())).isFalse();
        assertThat(Files.readAllBytes(dir.resolve(MODE.fileName()))).isEqualTo(before);
    }

    @Test
    void falschesPasswortLaesstOriginalUnveraendert(@TempDir Path dir) throws Exception {
        createPlainDatabase(dir);
        byte[] before = Files.readAllBytes(dir.resolve(MODE.fileName()));

        Throwable error = catchThrowable(() -> DatabaseEncryption.encryptIfNeeded(dir, MODE, "falsch-456".toCharArray()));

        assertThat(MasterPassword.isWrongPassword(error)).isTrue();
        assertThat(Files.readAllBytes(dir.resolve(MODE.fileName()))).isEqualTo(before);
        assertThat(dir.resolve(".verschluesseln-" + MODE.databaseName())).doesNotExist();
        assertThat(DatabaseEncryption.needsEncryption(dir, MODE)).isTrue();
    }

    @Test
    void ohneDatenbankGibtEsNichtsZuTun(@TempDir Path dir) throws Exception {
        assertThat(DatabaseEncryption.needsEncryption(dir, MODE)).isFalse();
        assertThat(DatabaseEncryption.encryptIfNeeded(dir, MODE, MASTER.toCharArray())).isFalse();
        assertThat(dir.resolve(MODE.fileName())).doesNotExist();
    }

    @Test
    void geoeffneteDatenbankWirdNichtUmgestellt(@TempDir Path dir) throws Exception {
        createPlainDatabase(dir);
        try (Connection ignored = DriverManager.getConnection(plainUrl(dir), DatabaseEncryption.USER, MASTER)) {
            Throwable error = catchThrowable(() -> DatabaseEncryption.encryptIfNeeded(dir, MODE, MASTER.toCharArray()));

            assertThat(error).hasMessageContaining("nicht verschlüsselt");
        }
        assertThat(DatabaseEncryption.needsEncryption(dir, MODE)).isTrue();
        assertThat(readPlainMarker(dir)).isEqualTo(MARKER);
    }

    private static String plainUrl(Path dir) {
        return "jdbc:h2:file:" + dir.resolve(MODE.databaseName()).toAbsolutePath();
    }

    private static void createPlainDatabase(Path dir) throws SQLException {
        try (Connection connection = DriverManager.getConnection(plainUrl(dir), DatabaseEncryption.USER, MASTER);
             Statement statement = connection.createStatement()) {
            statement.execute("CREATE TABLE probe (text VARCHAR(100))");
            statement.execute("INSERT INTO probe VALUES ('" + MARKER + "')");
        }
    }

    private static String readMarker(Path dir) throws SQLException {
        String password = new String(DatabaseKey.jdbcPassword(MASTER.toCharArray(), MODE));
        return query(plainUrl(dir) + ";CIPHER=AES", password);
    }

    private static String readPlainMarker(Path dir) throws SQLException {
        return query(plainUrl(dir), MASTER);
    }

    private static String query(String url, String password) throws SQLException {
        try (Connection connection = DriverManager.getConnection(url + ";IFEXISTS=TRUE", DatabaseEncryption.USER, password);
             Statement statement = connection.createStatement();
             ResultSet rows = statement.executeQuery("SELECT text FROM probe")) {
            rows.next();
            return rows.getString(1);
        }
    }

    /** Steht der Text im Klartext in einer Datei des Ordners? */
    private static boolean fileContains(Path dir, String text) throws IOException {
        try (var files = Files.list(dir)) {
            for (Path file : files.filter(Files::isRegularFile).toList()) {
                if (new String(Files.readAllBytes(file), StandardCharsets.ISO_8859_1).contains(text)) {
                    return true;
                }
            }
        }
        return false;
    }
}
