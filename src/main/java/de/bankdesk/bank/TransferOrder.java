package de.bankdesk.bank;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Ein Überweisungsauftrag (SEPA).
 *
 * @param recipientBic  optional ({@code null})
 * @param executionDate Termin für eine Terminüberweisung, {@code null} = sofort
 * @param instant       Echtzeitüberweisung (SEPA Instant); nur ohne Termin
 */
public record TransferOrder(String sourceIban, String sourceOwnerName, String recipientName, String recipientIban,
                            String recipientBic, BigDecimal amount, String currency, String purpose,
                            LocalDate executionDate, boolean instant) {

    /** Ohne Echtzeit. */
    public TransferOrder(String sourceIban, String sourceOwnerName, String recipientName, String recipientIban,
                         String recipientBic, BigDecimal amount, String currency, String purpose,
                         LocalDate executionDate) {
        this(sourceIban, sourceOwnerName, recipientName, recipientIban, recipientBic, amount, currency, purpose,
                executionDate, false);
    }
}
