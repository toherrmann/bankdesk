package de.bankdesk.service;

import de.bankdesk.domain.TransferStatus;

/**
 * Ergebnis einer ausgeführten Überweisung.
 *
 * @param pinWarning Hinweis, wenn sich die PIN nicht speichern ließ, sonst {@code null}
 */
public record TransferOutcome(long transferId, TransferStatus status, String message, String pinWarning) {
}
