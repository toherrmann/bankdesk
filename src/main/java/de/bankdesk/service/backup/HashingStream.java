package de.bankdesk.service.backup;

import java.io.FilterInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;

/** Zählt und prüft beim Lesen: Größe und SHA-256 des bisher Gelesenen. Schließt den Quellstrom nicht. */
final class HashingStream extends FilterInputStream {

    private final MessageDigest digest;
    private long size;

    HashingStream(InputStream in) {
        super(in);
        try {
            digest = MessageDigest.getInstance("SHA-256");
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public int read() throws IOException {
        int value = super.read();
        if (value >= 0) {
            digest.update((byte) value);
            size++;
        }
        return value;
    }

    @Override
    public int read(byte[] target, int offset, int length) throws IOException {
        int read = super.read(target, offset, length);
        if (read > 0) {
            digest.update(target, offset, read);
            size += read;
        }
        return read;
    }

    @Override
    public boolean markSupported() {
        return false;
    }

    @Override
    public void close() {
        // Einträge eines ZIP: den gemeinsamen Strom schließt der Besitzer
    }

    long size() {
        return size;
    }

    /** Prüfsumme (hex); nur einmal, nach dem Lesen. */
    String sha256() {
        return HexFormat.of().formatHex(digest.digest());
    }
}
