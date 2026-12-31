package de.bankdesk.service.backup;

import lombok.experimental.UtilityClass;

import javax.crypto.Cipher;
import javax.crypto.CipherOutputStream;
import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.IvParameterSpec;
import javax.crypto.spec.PBEKeySpec;
import javax.crypto.spec.SecretKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.SecureRandom;
import java.util.Arrays;

/**
 * Verschlüsselung der Sicherung im Format von {@code openssl enc}: {@code Salted__}, 8 Byte Salz, dann
 * AES-256-CBC; Schlüssel und IV aus PBKDF2-HMAC-SHA256. Bewusst kein eigenes Format, damit sich eine Sicherung auch
 * ohne BankDesk öffnen lässt:
 * <pre>openssl enc -d -aes-256-cbc -pbkdf2 -iter 600000 -md sha256 -in x.zip.enc -out x.zip</pre>
 * Die Rundenzahl steht nicht in der Datei, sie darf sich deshalb nie ändern. CBC erkennt Veränderungen nicht selbst;
 * das leisten die Prüfsummen im (mitverschlüsselten) Manifest.
 */
@UtilityClass
class BackupCipher {

    static final byte[] MAGIC = "Salted__".getBytes(StandardCharsets.US_ASCII);
    static final int ITERATIONS = 600_000;
    private static final int SALT_BYTES = 8;
    private static final int KEY_BYTES = 32;
    private static final int IV_BYTES = 16;

    /** Schreibt den Kopf und liefert den verschlüsselnden Datenstrom; erst {@code close} schreibt den letzten Block. */
    static OutputStream encrypt(OutputStream out, char[] password) throws IOException {
        byte[] salt = new byte[SALT_BYTES];
        new SecureRandom().nextBytes(salt);
        out.write(MAGIC);
        out.write(salt);
        return new CipherOutputStream(out, cipher(Cipher.ENCRYPT_MODE, password, salt));
    }

    /** Entschlüsselt; {@code in} steht hinter {@link #MAGIC}. */
    static InputStream decrypt(InputStream in, char[] password) throws IOException {
        byte[] salt = in.readNBytes(SALT_BYTES);
        if (salt.length < SALT_BYTES) {
            throw new IOException("Die Datei ist unvollständig.");
        }
        return new DecryptingStream(in, cipher(Cipher.DECRYPT_MODE, password, salt));
    }

    private static Cipher cipher(int mode, char[] password, byte[] salt) {
        PBEKeySpec spec = new PBEKeySpec(password, salt, ITERATIONS, (KEY_BYTES + IV_BYTES) * 8);
        byte[] derived = null;
        try {
            derived = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            Cipher cipher = Cipher.getInstance("AES/CBC/PKCS5Padding");
            cipher.init(mode, new SecretKeySpec(derived, 0, KEY_BYTES, "AES"),
                    new IvParameterSpec(derived, KEY_BYTES, IV_BYTES));
            return cipher;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Verschlüsselung der Sicherung nicht verfügbar.", e);
        } finally {
            spec.clearPassword();
            if (derived != null) {
                Arrays.fill(derived, (byte) 0);
            }
        }
    }

    /** Wie {@code CipherInputStream}, der einen beschädigten letzten Block aber stillschweigend als Dateiende meldet. */
    private static final class DecryptingStream extends InputStream {

        private final InputStream in;
        private final Cipher cipher;
        private final byte[] input = new byte[64 * 1024];
        private byte[] output = new byte[0];
        private int position;
        private boolean finished;

        DecryptingStream(InputStream in, Cipher cipher) {
            this.in = in;
            this.cipher = cipher;
        }

        @Override
        public int read() throws IOException {
            byte[] one = new byte[1];
            return read(one, 0, 1) < 0 ? -1 : one[0] & 0xFF;
        }

        @Override
        public int read(byte[] target, int offset, int length) throws IOException {
            if (length == 0) {
                return 0;
            }
            while (position == output.length) {
                if (finished) {
                    return -1;
                }
                fill();
            }
            int count = Math.min(length, output.length - position);
            System.arraycopy(output, position, target, offset, count);
            position += count;
            return count;
        }

        private void fill() throws IOException {
            int read = in.read(input);
            byte[] next;
            if (read < 0) {
                finished = true;
                try {
                    next = cipher.doFinal();
                } catch (GeneralSecurityException e) {
                    throw new IOException("Die Datei ist beschädigt oder unvollständig.", e);
                }
            } else {
                next = cipher.update(input, 0, read);
            }
            output = next == null ? new byte[0] : next;
            position = 0;
        }

        @Override
        public void close() throws IOException {
            in.close();
        }
    }
}
