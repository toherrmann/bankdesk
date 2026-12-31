package de.bankdesk.service.backup;

import tools.jackson.databind.DeserializationFeature;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.SerializationFeature;
import tools.jackson.databind.json.JsonMapper;

import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;

/**
 * Inhaltsverzeichnis einer Sicherung ({@code manifest.json}). Neue Felder sind jederzeit erlaubt (ältere Versionen
 * überlesen sie); {@link #FORMAT_VERSION} steigt nur, wenn sich der Aufbau unverträglich ändert. Leser für ältere
 * Formatversionen bleiben dann im Code. Beschreibung des Formats: {@code docs/datensicherung.md}.
 *
 * @param schemaVersion Flyway-Version der Tabellen; beim Zurückspielen wandeln die Migrationen ab dort die Daten um
 * @param database      Name der Datenbank ({@code bankdesk} oder {@code bankdesk-test})
 * @param files         alle Dateien außer dem Manifest selbst
 * @param tables        Zeilenzahl je Tabelle (Name klein geschrieben)
 */
record BackupManifest(String format, int formatVersion, String schemaVersion, String appVersion,
                      LocalDateTime createdAt, String database, List<FileEntry> files, Map<String, Integer> tables) {

    static final String FORMAT = "bankdesk-sicherung";
    static final int FORMAT_VERSION = 1;

    static final JsonMapper JSON = JsonMapper.builder()
            .disable(DeserializationFeature.FAIL_ON_UNKNOWN_PROPERTIES)
            .build();

    /** Eine Datei der Sicherung mit Größe und SHA-256 (hex). */
    record FileEntry(String path, long size, String sha256) {
    }

    byte[] toJson() {
        return JSON.writer().with(SerializationFeature.INDENT_OUTPUT).writeValueAsBytes(this);
    }

    /** Liest das Manifest; Format und Formatversion werden zuerst geprüft, weil der Rest davon abhängt. */
    static BackupManifest parse(byte[] json) {
        try {
            JsonNode tree = JSON.readTree(json);
            if (!FORMAT.equals(tree.path("format").asString(""))) {
                throw new BackupException("Die Datei ist keine BankDesk-Sicherung.");
            }
            if (tree.path("formatVersion").asInt(0) > FORMAT_VERSION) {
                throw newerVersion();
            }
            BackupManifest manifest = JSON.treeToValue(tree, BackupManifest.class);
            if (manifest.schemaVersion() == null || manifest.createdAt() == null || manifest.database() == null
                    || manifest.files() == null || manifest.tables() == null) {
                throw new BackupException("Das Inhaltsverzeichnis der Sicherung ist unvollständig.");
            }
            return manifest;
        } catch (tools.jackson.core.JacksonException e) {
            throw new BackupException("Das Inhaltsverzeichnis der Sicherung ist nicht lesbar.", e);
        }
    }

    static BackupException newerVersion() {
        return new BackupException("Die Sicherung stammt aus einer neueren Version von BankDesk. "
                + "Bitte zuerst BankDesk aktualisieren.");
    }
}
