package de.bankdesk.service;

import de.bankdesk.domain.TransferStatus;

/** Ergebnis einer ausgeführten Überweisung. */
public record TransferOutcome(long transferId, TransferStatus status, String message) {
}
