package de.bankdesk.service;

import de.bankdesk.bank.SyncResult.BookingData;

import java.math.BigDecimal;
import java.time.LocalDate;

/** Ein aus einer CSV-Datei gelesener Umsatz mit seiner Zeile in der Datei. */
public record ImportedBooking(int line, LocalDate bookingDate, LocalDate valueDate, BigDecimal amount,
                              String currency, String counterparty, String counterpartyIban, String purpose,
                              String category, String ledgerAccountNumber, BigDecimal balanceAfter) {

    /** Ohne Saldo nach der Buchung. */
    public ImportedBooking(int line, LocalDate bookingDate, LocalDate valueDate, BigDecimal amount, String currency,
                           String counterparty, String counterpartyIban, String purpose, String category,
                           String ledgerAccountNumber) {
        this(line, bookingDate, valueDate, amount, currency, counterparty, counterpartyIban, purpose, category,
                ledgerAccountNumber, null);
    }

    /** Fachliche Daten wie bei einem Bankabruf (für den Fingerprint). */
    BookingData toBookingData() {
        return new BookingData(bookingDate, valueDate, amount, currency, counterparty, counterpartyIban, purpose,
                null);
    }
}
