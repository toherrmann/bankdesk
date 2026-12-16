package de.bankdesk.service;

import de.bankdesk.domain.ScheduledTransfer;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Lesemodell einer gespeicherten Terminüberweisung für die Oberfläche. */
public record ScheduledTransferRow(long id, String orderId, String recipientName, String recipientIban,
                                   String recipientBic, BigDecimal amount, String currency, String purpose,
                                   LocalDate executionDate, boolean canDelete) {

    static ScheduledTransferRow of(ScheduledTransfer transfer) {
        return new ScheduledTransferRow(transfer.getId(), transfer.getOrderId(), transfer.getRecipientName(),
                transfer.getRecipientIban(), transfer.getRecipientBic(), transfer.getAmount(), transfer.getCurrency(),
                transfer.getPurpose(), transfer.getExecutionDate(), transfer.isCanDelete());
    }
}
