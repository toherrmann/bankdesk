package de.bankdesk.service.backup;

import java.time.LocalDateTime;

/** Was in einer geprüften Sicherung steckt (Anzeige vor dem Zurückspielen). */
public record BackupPreview(LocalDateTime createdAt, String appVersion, int accesses, int accounts, int bookings,
                            int statements) {

    static BackupPreview of(BackupManifest manifest) {
        var tables = manifest.tables();
        return new BackupPreview(manifest.createdAt(), manifest.appVersion(), tables.getOrDefault("bank_access", 0),
                tables.getOrDefault("account", 0), tables.getOrDefault("booking_entry", 0),
                (int) manifest.files().stream().filter(f -> f.path().startsWith(BackupWriter.STATEMENTS)).count());
    }
}
