package de.bankdesk.service;

import de.bankdesk.bank.Schedule;
import de.bankdesk.domain.StandingOrder;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Lesemodell eines gespeicherten Dauerauftrags für die Oberfläche. */
public record StandingOrderRow(long id, String orderId, String recipientName, String recipientIban,
                               String recipientBic, BigDecimal amount, String currency, String purpose,
                               LocalDate firstDate, Schedule schedule, LocalDate lastDate, LocalDate nextDate,
                               boolean canChange, boolean canDelete) {

    static StandingOrderRow of(StandingOrder order) {
        return new StandingOrderRow(order.getId(), order.getOrderId(), order.getRecipientName(),
                order.getRecipientIban(), order.getRecipientBic(), order.getAmount(), order.getCurrency(),
                order.getPurpose(), order.getFirstDate(),
                new Schedule(order.getTimeUnit(), order.getTurnus(), order.getExecutionDay()), order.getLastDate(),
                order.getNextDate(), order.isCanChange(), order.isCanDelete());
    }
}
