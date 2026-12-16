package de.bankdesk.bank;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Eine bei der Bank vorgemerkte Terminüberweisung. */
public record ScheduledTransferData(String orderId, String recipientName, String recipientIban, String recipientBic,
                                    BigDecimal amount, String currency, String purpose, LocalDate executionDate,
                                    boolean canDelete) {
}
