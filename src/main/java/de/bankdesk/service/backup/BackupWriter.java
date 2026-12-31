package de.bankdesk.service.backup;

import de.bankdesk.service.backup.BackupManifest.FileEntry;

import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * Schreibt eine Sicherung als ZIP, mit Passwort gleich verschlüsselt ({@link BackupCipher}), sodass nie Klartext auf der
 * Platte liegt. Das Manifest kommt zuletzt, weil es die Prüfsummen aller Dateien enthält.
 */
final class BackupWriter implements AutoCloseable {

    static final String MANIFEST = "manifest.json";
    static final String README = "LIESMICH.txt";
    static final String TABLES = "daten/";
    static final String STATEMENTS = "kontoauszuege/";

    private static final String README_TEXT = """
            BankDesk-Datensicherung
            =======================

            manifest.json        Inhaltsverzeichnis: Format, Schemaversion, Zeitpunkt, Prüfsummen (SHA-256)
            daten/*.json         je Tabelle der Datenbank eine Datei (UTF-8): Spalten mit SQL-Typ, dann je Datensatz
                                 eine Zeile. Beträge stehen als Text mit Dezimalpunkt, Datum und Zeit nach ISO 8601,
                                 Binärdaten in Base64.
            kontoauszuege/       elektronische Kontoauszüge als PDF

            Zurückspielen: in BankDesk unten rechts auf „Datensicherung …“ klicken, dann „Wiederherstellen“.
            Nicht enthalten sind PINs, PSD2-Schlüssel und das Masterpasswort.

            Verschlüsselte Sicherungen (.zip.enc) lassen sich auch ohne BankDesk öffnen:
            openssl enc -d -aes-256-cbc -pbkdf2 -iter 600000 -md sha256 -in SICHERUNG.zip.enc -out SICHERUNG.zip
            """;

    private final ZipOutputStream zip;
    private final List<FileEntry> files = new ArrayList<>();
    private final Map<String, Integer> tables = new LinkedHashMap<>();

    /** @param password {@code null} = unverschlüsselt */
    BackupWriter(Path file, char[] password) throws IOException {
        OutputStream out = new BufferedOutputStream(Files.newOutputStream(file), 64 * 1024);
        try {
            zip = new ZipOutputStream(password == null ? out : BackupCipher.encrypt(out, password),
                    StandardCharsets.UTF_8);
        } catch (IOException | RuntimeException e) {
            out.close();
            throw e;
        }
        add(README, README_TEXT.getBytes(StandardCharsets.UTF_8));
    }

    void addTable(String name, BackupTables.Exported table) throws IOException {
        add(TABLES + name + ".json", table.json());
        tables.put(name, table.rows());
    }

    /** @param relativePath Pfad im Archivordner, mit {@code /} */
    void addStatement(String relativePath, Path file) throws IOException {
        try (InputStream in = Files.newInputStream(file)) {
            add(STATEMENTS + relativePath, in);
        }
    }

    BackupManifest finish(String schemaVersion, String appVersion, LocalDateTime createdAt, String database)
            throws IOException {
        BackupManifest manifest = new BackupManifest(BackupManifest.FORMAT, BackupManifest.FORMAT_VERSION, schemaVersion,
                appVersion, createdAt, database, List.copyOf(files), tables);
        zip.putNextEntry(new ZipEntry(MANIFEST));
        zip.write(manifest.toJson());
        zip.closeEntry();
        return manifest;
    }

    private void add(String path, byte[] content) throws IOException {
        add(path, new java.io.ByteArrayInputStream(content));
    }

    private void add(String path, InputStream content) throws IOException {
        zip.putNextEntry(new ZipEntry(path));
        HashingStream hashing = new HashingStream(content);
        hashing.transferTo(zip);
        zip.closeEntry();
        files.add(new FileEntry(path, hashing.size(), hashing.sha256()));
    }

    @Override
    public void close() throws IOException {
        zip.close();
    }
}
