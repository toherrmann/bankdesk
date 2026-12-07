package de.bankdesk.service;

import de.bankdesk.bank.SyncResult.BookingData;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.BookingSource;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Lesemodell eines Umsatzes für die Tabelle. {@code ledgerAccountName} ist die Bezeichnung des
 * zugeordneten Sachkontos aus dem Kontenplan, {@code null}, wenn keins zugeordnet oder die Nummer unbekannt ist;
 * {@code source} die Herkunft (Bankabruf oder CSV-Import). {@code pending} kennzeichnet eine Vormerkung der
 * Bank: nicht gespeichert, {@code id} 0, kein Sachkonto (siehe {@link PendingBookingService}).
 */
public record BookingRow(long id, LocalDate bookingDate, LocalDate valueDate, BigDecimal amount, String currency,
                         String counterparty, String counterpartyIban, String purpose, String category,
                         String bankReference, String ledgerAccountNumber, String ledgerAccountName,
                         BookingSource source, boolean pending) {

    /** Gebuchter Umsatz. */
    public BookingRow(long id, LocalDate bookingDate, LocalDate valueDate, BigDecimal amount, String currency,
                      String counterparty, String counterpartyIban, String purpose, String category,
                      String bankReference, String ledgerAccountNumber, String ledgerAccountName,
                      BookingSource source) {
        this(id, bookingDate, valueDate, amount, currency, counterparty, counterpartyIban, purpose, category,
                bankReference, ledgerAccountNumber, ledgerAccountName, source, false);
    }

    static BookingRow of(BookingEntry entry, String ledgerAccountName) {
        return new BookingRow(entry.getId(), entry.getBookingDate(), entry.getValueDate(), entry.getAmount(),
                entry.getCurrency(), entry.getCounterparty(), entry.getCounterpartyIban(), entry.getPurpose(),
                entry.getCategory(), entry.getBankReference(), entry.getLedgerAccountNumber(), ledgerAccountName,
                entry.getSource());
    }

    /** Vormerkung der Bank; ohne Währung gilt {@code accountCurrency}. */
    static BookingRow pending(BookingData data, String accountCurrency) {
        return new BookingRow(0, data.bookingDate(), data.valueDate(), data.amount(),
                data.currency() != null ? data.currency() : accountCurrency, data.counterpartyName(),
                data.counterpartyIban(), data.purpose(), null, data.bankReference(), null, null,
                BookingSource.BANK, true);
    }
}
