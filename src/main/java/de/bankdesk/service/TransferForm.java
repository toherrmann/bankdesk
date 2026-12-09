package de.bankdesk.service;

import java.time.LocalDate;

/**
 * Eingaben des Überweisungsdialogs (unbereinigt, Betrag als Text in deutscher Schreibweise).
 *
 * @param executionDate Termin, {@code null} = sofort
 * @param instant       Echtzeitüberweisung (nur ohne Termin)
 */
public record TransferForm(Long accountId, String recipientName, String recipientIban, String recipientBic,
                           String amountText, String purpose, LocalDate executionDate, boolean instant) {

    /** Ohne Echtzeit. */
    public TransferForm(Long accountId, String recipientName, String recipientIban, String recipientBic,
                        String amountText, String purpose, LocalDate executionDate) {
        this(accountId, recipientName, recipientIban, recipientBic, amountText, purpose, executionDate, false);
    }
}
