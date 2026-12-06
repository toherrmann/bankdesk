package de.bankdesk.service;

/** Ergebnis eines CSV-Imports in einen Kontenplan. */
public record ChartImportResult(long chartId, String chartName, int created, int updated) {
}
