package de.bankdesk;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.sql.DriverManager;
import java.sql.SQLException;

import static org.assertj.core.api.Assertions.assertThat;

/** Testdaten sind keine echten Passwörter. */
class DatabaseKeyTest {

    @Test
    void dateipasswortIstStabilOhneLeerzeichenUndJeDatenbankVerschieden() {
        char[] first = DatabaseKey.filePassword("mit Leer zeichen".toCharArray(), DatabaseMode.PRODUCTION);
        char[] second = DatabaseKey.filePassword("mit Leer zeichen".toCharArray(), DatabaseMode.PRODUCTION);
        char[] test = DatabaseKey.filePassword("mit Leer zeichen".toCharArray(), DatabaseMode.TEST);

        assertThat(first).hasSize(64).containsExactly(second).doesNotContain(' ');
        assertThat(new String(first)).matches("[0-9a-f]{64}").isNotEqualTo(new String(test));
    }

    @Test
    void jdbcPasswortIstDateipasswortLeerzeichenMasterpasswort() {
        char[] file = DatabaseKey.filePassword("geheim 123".toCharArray(), DatabaseMode.TEST);

        char[] jdbc = DatabaseKey.jdbcPassword("geheim 123".toCharArray(), DatabaseMode.TEST);

        assertThat(new String(jdbc)).isEqualTo(new String(file) + " geheim 123");
    }

    @Test
    void erkenntVerschluesselteDatei(@TempDir Path dir) throws IOException, SQLException {
        Path plain = dir.resolve("klar");
        DriverManager.getConnection("jdbc:h2:file:" + plain, "bankdesk", "pw").close();
        Path encrypted = dir.resolve("geheim");
        DriverManager.getConnection("jdbc:h2:file:" + encrypted + ";CIPHER=AES", "bankdesk", "datei pw").close();
        Path empty = Files.writeString(dir.resolve("leer.mv.db"), "", StandardCharsets.ISO_8859_1);

        assertThat(DatabaseKey.isEncrypted(dir.resolve("klar.mv.db"))).isFalse();
        assertThat(DatabaseKey.isEncrypted(dir.resolve("geheim.mv.db"))).isTrue();
        assertThat(DatabaseKey.isEncrypted(empty)).isFalse();
    }
}
