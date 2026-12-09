package de.bankdesk.service.filter;

import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.BookingSource;
import de.bankdesk.service.LedgerAccountService;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Sicht eines {@link ImportFilter} auf einen Umsatz: alle Felder lesbar, schreibbar nur die freigegebenen
 * (derzeit das Sachkonto). Die Felder des Fingerprints (Datum, Betrag, Gegenpartei, Zweck …) lassen sich nicht
 * ändern.
 */
public final class FilterableBooking {

    private final BookingEntry entry;

    public FilterableBooking(BookingEntry entry) {
        this.entry = entry;
    }

    public LocalDate bookingDate() {
        return entry.getBookingDate();
    }

    public LocalDate valueDate() {
        return entry.getValueDate();
    }

    public BigDecimal amount() {
        return entry.getAmount();
    }

    public String currency() {
        return entry.getCurrency();
    }

    public String counterparty() {
        return entry.getCounterparty();
    }

    public String counterpartyIban() {
        return entry.getCounterpartyIban();
    }

    public String purpose() {
        return entry.getPurpose();
    }

    public String category() {
        return entry.getCategory();
    }

    public BookingSource source() {
        return entry.getSource();
    }

    public String ledgerAccountNumber() {
        return entry.getLedgerAccountNumber();
    }

    /**
     * Setzt das Sachkonto (nur Ziffern, höchstens 10; leer entfernt es).
     *
     * @throws de.bankdesk.service.ValidationException wenn die Nummer ungültig ist
     */
    public void setLedgerAccountNumber(String number) {
        entry.setLedgerAccountNumber(LedgerAccountService.normalizeNumber(number));
    }
}
