package de.bankdesk.service.backup;

import de.bankdesk.service.backup.BackupManifest.FileEntry;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.JsonNode;

import java.io.BufferedInputStream;
import java.io.EOFException;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;
import java.util.zip.ZipEntry;
import java.util.zip.ZipException;
import java.util.zip.ZipInputStream;

/**
 * Liest eine Sicherung. {@link #read} prüft die ganze Datei (Prüfsummen, Vollständigkeit, Zeilenzahlen, Pfade), bevor
 * etwas davon verwendet wird; die PDFs holt danach ein zweiter Durchgang ({@link #statements}), damit Entschlüsseltes
 * nie zwischengespeichert werden muss.
 */
final class BackupReader {

    private static final byte[] ZIP_MAGIC = {'P', 'K', 3, 4};
    /** Obergrenze je JSON-Datei im Speicher (Schutz vor präparierten Archiven). */
    private static final int MAX_JSON_BYTES = 512 * 1024 * 1024;

    /** Geprüfter Inhalt: Manifest und JSON je Tabelle. */
    record Contents(BackupManifest manifest, Map<String, JsonNode> tables) {
    }

    interface StatementHandler {
        void handle(String relativePath, InputStream pdf, String sha256) throws IOException;
    }

    private final Path file;
    private final char[] password;

    /** @param password gehört dem Aufrufer; {@code null} = keins angegeben */
    BackupReader(Path file, char[] password) {
        this.file = file;
        this.password = password;
    }

    /** Ist die Datei verschlüsselt (Passwort nötig)? */
    static boolean isEncrypted(Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            return Arrays.equals(in.readNBytes(BackupCipher.MAGIC.length), BackupCipher.MAGIC);
        }
    }

    Contents read() throws IOException {
        Map<String, FileEntry> found = new HashMap<>();
        Map<String, JsonNode> tables = new HashMap<>();
        BackupManifest manifest = null;
        try (InputStream in = open(); ZipInputStream zip = new ZipInputStream(in, StandardCharsets.UTF_8)) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                String name = safe(entry.getName());
                HashingStream content = new HashingStream(zip);
                if (name.equals(BackupWriter.MANIFEST)) {
                    manifest = BackupManifest.parse(json(content));
                    continue;
                }
                if (name.startsWith(BackupWriter.TABLES) && name.endsWith(".json")) {
                    tables.put(name.substring(BackupWriter.TABLES.length(), name.length() - ".json".length()),
                            BackupManifest.JSON.readTree(json(content)));
                } else {
                    content.transferTo(OutputStream.nullOutputStream());
                }
                if (found.put(name, new FileEntry(name, content.size(), content.sha256())) != null) {
                    throw damaged(null);
                }
            }
            in.transferTo(OutputStream.nullOutputStream()); // bis zum Ende: erst dort prüft die Entschlüsselung
        } catch (JacksonException | IllegalArgumentException | EOFException | ZipException e) {
            throw damaged(e);
        }
        if (manifest == null) {
            throw new BackupException("Die Datei ist keine vollständige BankDesk-Sicherung (Inhaltsverzeichnis fehlt).");
        }
        Map<String, FileEntry> expected = manifest.files().stream()
                .collect(Collectors.toMap(FileEntry::path, Function.identity(), (a, b) -> a));
        if (!expected.equals(found) || !tables.keySet().equals(manifest.tables().keySet())) {
            throw damaged(null);
        }
        manifest.tables().forEach((name, rows) -> {
            if (tables.get(name).path("rows").size() != rows) {
                throw damaged(null);
            }
        });
        return new Contents(manifest, tables);
    }

    /** Zweiter Durchgang: alle Kontoauszüge. Der Empfänger liest den Strom ganz und prüft {@code sha256}. */
    void statements(BackupManifest manifest, StatementHandler handler) throws IOException {
        Map<String, String> hashes = manifest.files().stream()
                .collect(Collectors.toMap(FileEntry::path, FileEntry::sha256, (a, b) -> a));
        try (InputStream in = open(); ZipInputStream zip = new ZipInputStream(in, StandardCharsets.UTF_8)) {
            for (ZipEntry entry = zip.getNextEntry(); entry != null; entry = zip.getNextEntry()) {
                String name = safe(entry.getName());
                if (name.startsWith(BackupWriter.STATEMENTS)) {
                    String sha256 = hashes.get(name);
                    if (sha256 == null) {
                        throw damaged(null);
                    }
                    handler.handle(name.substring(BackupWriter.STATEMENTS.length()), new HashingStream(zip), sha256);
                }
            }
        }
    }

    private InputStream open() throws IOException {
        BufferedInputStream raw = new BufferedInputStream(Files.newInputStream(file), 64 * 1024);
        try {
            raw.mark(16);
            boolean encrypted = Arrays.equals(raw.readNBytes(BackupCipher.MAGIC.length), BackupCipher.MAGIC);
            if (!encrypted) {
                raw.reset();
                if (!startsAsZip(raw)) {
                    throw new BackupException("Die Datei ist keine BankDesk-Sicherung.");
                }
                return raw;
            }
            if (password == null || password.length == 0) {
                throw new BackupException.WrongPassword("Die Sicherung ist verschlüsselt. Bitte das Passwort eingeben.");
            }
            BufferedInputStream plain = new BufferedInputStream(BackupCipher.decrypt(raw, password), 64 * 1024);
            if (!startsAsZip(plain)) {
                throw new BackupException.WrongPassword("Das Passwort passt nicht zu dieser Sicherung.");
            }
            return plain;
        } catch (IOException | RuntimeException e) {
            raw.close();
            throw e;
        }
    }

    private static boolean startsAsZip(BufferedInputStream in) throws IOException {
        in.mark(16);
        byte[] start;
        try {
            start = in.readNBytes(ZIP_MAGIC.length);
        } catch (IOException e) {
            return false; // sehr kurze Datei und falsches Passwort: schon der letzte Block passt nicht
        }
        in.reset();
        return Arrays.equals(start, ZIP_MAGIC);
    }

    private static byte[] json(InputStream content) throws IOException {
        byte[] bytes = content.readNBytes(MAX_JSON_BYTES + 1);
        if (bytes.length > MAX_JSON_BYTES) {
            throw new BackupException("Eine Datei der Sicherung ist zu groß.");
        }
        return bytes;
    }

    /** Nur relative Pfade ohne „..“, damit nichts außerhalb des Archivordners landet. */
    private static String safe(String name) {
        if (name.isEmpty() || name.startsWith("/") || name.contains("\\") || name.contains(":")
                || Arrays.asList(name.split("/")).contains("..")) {
            throw new BackupException("Die Sicherung enthält einen unzulässigen Dateipfad.");
        }
        return name;
    }

    private static BackupException damaged(Exception cause) {
        return new BackupException("Die Sicherung ist beschädigt oder wurde verändert.", cause);
    }
}
