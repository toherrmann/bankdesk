package de.bankdesk.service;

/** Lesemodell eines Sachkontos für die Oberfläche. */
public record LedgerAccountView(long id, String number, String name) {
}
