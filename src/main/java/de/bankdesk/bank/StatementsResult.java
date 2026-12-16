package de.bankdesk.bank;

import java.util.List;

/**
 * Ergebnis eines Abrufs elektronischer Kontoauszüge.
 *
 * @param statements        gelieferte Auszüge (nur PDF)
 * @param confirmedReceipts die Quittungen aus {@code pendingReceipts}, die die Bank angenommen hat
 * @param warnings          Hinweise der Bank und übersprungene Einträge
 * @param tanMethod         in der Sitzung verwendetes TAN-Verfahren, falls bekannt
 */
public record StatementsResult(List<StatementData> statements, List<byte[]> confirmedReceipts,
                               List<String> warnings, String tanMethod) {
}
