package de.bankdesk.service;

import java.util.List;

/**
 * Ergebnis eines Abrufs von Kontoauszügen.
 *
 * @param added             neu archivierte Auszüge
 * @param duplicates        erneut gelieferte, schon archivierte Auszüge
 * @param confirmedReceipts von der Bank angenommene Quittungen früherer Auszüge
 * @param pinWarning        Hinweis, wenn sich die PIN nicht speichern ließ, sonst {@code null}
 */
public record StatementsFetchOutcome(int added, int duplicates, int confirmedReceipts, List<String> warnings,
                                     String pinWarning) {
}
