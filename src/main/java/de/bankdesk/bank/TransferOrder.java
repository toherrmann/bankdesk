package de.bankdesk.bank;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Ein Überweisungsauftrag (SEPA).
 *
 * @param recipientBic  optional ({@code null})
 * @param executionDate Termin für eine Terminüberweisung, {@code null} = sofort
 */
public record TransferOrder(String sourceIban, String sourceOwnerName, String recipientName, String recipientIban,
                            String recipientBic, BigDecimal amount, String currency, String purpose,
                            LocalDate executionDate) {
}
