package de.bankdesk.service;

import java.time.LocalDateTime;
import java.util.List;

/**
 * Archivierte Kontoauszüge eines Kontos.
 *
 * @param fetchedAt Zeitpunkt des letzten Abrufs, {@code null} = nie abgerufen
 */
public record StatementsView(AccountView account, LocalDateTime fetchedAt, List<StatementRow> statements) {
}
