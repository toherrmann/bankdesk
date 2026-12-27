package de.bankdesk;

import lombok.experimental.UtilityClass;

import javax.crypto.SecretKeyFactory;
import javax.crypto.spec.PBEKeySpec;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.security.GeneralSecurityException;
import java.util.Arrays;

/**
 * Schlüssel der verschlüsselten H2-Datei ({@code CIPHER=AES}, Feature 38). H2 erwartet dann als Passwort
 * „Dateipasswort Leerzeichen Benutzerpasswort“ und trennt am <em>ersten</em> Leerzeichen; den Dateischlüssel
 * leitet H2 selbst nur mit 10 Hash-Runden ab ({@code org.h2.store.fs.encrypt.FileEncrypt}). Deshalb ist das
 * Dateipasswort nicht das Masterpasswort selbst, sondern PBKDF2 daraus (viele Runden, als Hex ohne
 * Leerzeichen); das Benutzerpasswort bleibt das Masterpasswort, damit vorhandene Datenbanken passen.
 * Keine Spring-Bean, läuft vor dem Spring-Kontext. Ergebnisse werden nie geloggt.
 */
@UtilityClass
public class DatabaseKey {

    /** Anfang jeder von H2 verschlüsselten Datei. */
    private static final byte[] ENCRYPTED_HEADER = "H2encrypt\n".getBytes(StandardCharsets.ISO_8859_1);

    static final int ITERATIONS = 600_000;
    private static final int KEY_BITS = 256;
    private static final char[] HEX = "0123456789abcdef".toCharArray();

    /**
     * Dateipasswort für H2: PBKDF2-HMAC-SHA256 über das Masterpasswort, Salz aus dem Namen der Datenbank
     * (H2 legt zusätzlich ein zufälliges Salz in die Datei). Der Aufrufer überschreibt das Ergebnis nach Gebrauch.
     */
    public static char[] filePassword(char[] masterPassword, DatabaseMode mode) {
        byte[] salt = ("bankdesk-h2:" + mode.databaseName()).getBytes(StandardCharsets.UTF_8);
        PBEKeySpec spec = new PBEKeySpec(masterPassword, salt, ITERATIONS, KEY_BITS);
        byte[] key = null;
        try {
            key = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).getEncoded();
            char[] hex = new char[key.length * 2];
            for (int i = 0; i < key.length; i++) {
                hex[2 * i] = HEX[(key[i] >> 4) & 0xF];
                hex[2 * i + 1] = HEX[key[i] & 0xF];
            }
            return hex;
        } catch (GeneralSecurityException e) {
            throw new IllegalStateException("Schlüssel der Datenbank konnte nicht berechnet werden.", e);
        } finally {
            spec.clearPassword();
            if (key != null) {
                Arrays.fill(key, (byte) 0);
            }
        }
    }

    /** Passwort für die JDBC-Verbindung mit {@code CIPHER=AES}: Dateipasswort, Leerzeichen, Masterpasswort. */
    public static char[] jdbcPassword(char[] masterPassword, DatabaseMode mode) {
        char[] filePassword = filePassword(masterPassword, mode);
        try {
            char[] result = new char[filePassword.length + 1 + masterPassword.length];
            System.arraycopy(filePassword, 0, result, 0, filePassword.length);
            result[filePassword.length] = ' ';
            System.arraycopy(masterPassword, 0, result, filePassword.length + 1, masterPassword.length);
            return result;
        } finally {
            Arrays.fill(filePassword, '\0');
        }
    }

    /** Ist die Datei schon von H2 verschlüsselt? */
    public static boolean isEncrypted(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return Arrays.equals(in.readNBytes(ENCRYPTED_HEADER.length), ENCRYPTED_HEADER);
        }
    }
}
