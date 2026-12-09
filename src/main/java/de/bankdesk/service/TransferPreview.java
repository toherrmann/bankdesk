package de.bankdesk.service;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Geprüfter Überweisungsauftrag für die Bestätigungsansicht; IBAN/BIC normalisiert. {@code instant} = Echtzeit. */
public record TransferPreview(long accountId, String accountName, String sourceIban, String ownerName,
                              String recipientName, String recipientIban, String recipientBic, BigDecimal amount,
                              String currency, String purpose, LocalDate executionDate, boolean instant) {

    /** Ohne Echtzeit. */
    public TransferPreview(long accountId, String accountName, String sourceIban, String ownerName,
                           String recipientName, String recipientIban, String recipientBic, BigDecimal amount,
                           String currency, String purpose, LocalDate executionDate) {
        this(accountId, accountName, sourceIban, ownerName, recipientName, recipientIban, recipientBic, amount,
                currency, purpose, executionDate, false);
    }
}
