package de.bankdesk.service.backup;

import java.nio.file.Path;

/**
 * Fertige, geprüfte Sicherung.
 *
 * @param statements        gesicherte Kontoauszüge
 * @param missingStatements Kontoauszüge, deren PDF im Archivordner fehlt
 */
public record BackupResult(Path file, long size, int bookings, int statements, int missingStatements) {
}
