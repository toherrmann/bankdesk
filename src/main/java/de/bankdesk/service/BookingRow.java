package de.bankdesk.service;

import de.bankdesk.domain.BookingEntry;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Lesemodell eines Umsatzes für die Tabelle. */
public record BookingRow(long id, LocalDate bookingDate, LocalDate valueDate, BigDecimal amount, String currency,
                         String counterparty, String counterpartyIban, String purpose, String category) {

    static BookingRow of(BookingEntry entry) {
        return new BookingRow(entry.getId(), entry.getBookingDate(), entry.getValueDate(), entry.getAmount(),
                entry.getCurrency(), entry.getCounterparty(), entry.getCounterpartyIban(), entry.getPurpose(),
                entry.getCategory());
    }
}
