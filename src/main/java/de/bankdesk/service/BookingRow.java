package de.bankdesk.service;

import de.bankdesk.domain.BookingEntry;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Lesemodell eines Umsatzes für die Tabelle. {@code ledgerAccountName} ist die Bezeichnung des
 * zugeordneten Sachkontos aus dem Kontenplan, {@code null}, wenn keins zugeordnet oder die Nummer unbekannt ist.
 */
public record BookingRow(long id, LocalDate bookingDate, LocalDate valueDate, BigDecimal amount, String currency,
                         String counterparty, String counterpartyIban, String purpose, String category,
                         String bankReference, String ledgerAccountNumber, String ledgerAccountName) {

    static BookingRow of(BookingEntry entry, String ledgerAccountName) {
        return new BookingRow(entry.getId(), entry.getBookingDate(), entry.getValueDate(), entry.getAmount(),
                entry.getCurrency(), entry.getCounterparty(), entry.getCounterpartyIban(), entry.getPurpose(),
                entry.getCategory(), entry.getBankReference(), entry.getLedgerAccountNumber(), ledgerAccountName);
    }
}
