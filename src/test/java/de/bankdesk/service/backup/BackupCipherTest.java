package de.bankdesk.service.backup;

import org.junit.jupiter.api.Test;

import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class BackupCipherTest {

    /** Erzeugt mit openssl 3.0.13: enc -aes-256-cbc -pbkdf2 -iter 600000 -md sha256 -pass pass:geheim-Äöü */
    private static final String FROM_OPENSSL = "U2FsdGVkX1+AxfCORPKDJy/TqF7WuKGAmZYQuDKQqOkSQGVbkf4ix4SKHhlqVuk7FqY9p/yadPdGIXnuU/au1Q==";

    @Test
    void liestWasOpensslSchreibt() throws IOException {
        assertThat(decrypt(Base64.getDecoder().decode(FROM_OPENSSL), "geheim-Äöü"))
                .isEqualTo("BankDesk prüft openssl-Verträglichkeit");
    }

    @Test
    void rundlauf() throws IOException {
        assertThat(decrypt(encrypt("Inhalt", "passwort"), "passwort")).isEqualTo("Inhalt");
    }

    @Test
    void abgeschnitteneDateiFaelltAuf() throws IOException {
        byte[] encrypted = encrypt("x".repeat(100), "passwort");

        assertThatThrownBy(() -> decrypt(Arrays.copyOf(encrypted, encrypted.length - 5), "passwort"))
                .isInstanceOf(IOException.class).hasMessageContaining("unvollständig");
    }

    private static byte[] encrypt(String text, String password) throws IOException {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        try (var encrypting = BackupCipher.encrypt(out, password.toCharArray())) {
            encrypting.write(text.getBytes(StandardCharsets.UTF_8));
        }
        return out.toByteArray();
    }

    private static String decrypt(byte[] encrypted, String password) throws IOException {
        ByteArrayInputStream in = new ByteArrayInputStream(encrypted);
        assertThat(in.readNBytes(8)).isEqualTo(BackupCipher.MAGIC);
        return new String(BackupCipher.decrypt(in, password.toCharArray()).readAllBytes(), StandardCharsets.UTF_8);
    }
}
