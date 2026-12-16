package de.bankdesk.service.datev;

import java.nio.file.Path;

/** Ergebnis des DATEV-Exports: Anzahl geschriebener Umsätze und Datei. */
public record DatevExportResult(int count, Path file) {
}
