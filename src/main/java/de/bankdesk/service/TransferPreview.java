package de.bankdesk.service;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Geprüfter Überweisungsauftrag für die Bestätigungsansicht; IBAN/BIC normalisiert. */
public record TransferPreview(long accountId, String accountName, String sourceIban, String ownerName,
                              String recipientName, String recipientIban, String recipientBic, BigDecimal amount,
                              String currency, String purpose, LocalDate executionDate) {
}
