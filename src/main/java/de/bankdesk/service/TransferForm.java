package de.bankdesk.service;

import java.time.LocalDate;

/**
 * Eingaben des Überweisungsdialogs (unbereinigt, Betrag als Text in deutscher Schreibweise).
 *
 * @param executionDate Termin, {@code null} = sofort
 */
public record TransferForm(Long accountId, String recipientName, String recipientIban, String recipientBic,
                           String amountText, String purpose, LocalDate executionDate) {
}
