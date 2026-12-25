package de.bankdesk.service.filter;

import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.BookingSource;
import de.bankdesk.service.LedgerAccountService;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Sicht eines {@link ImportFilter} auf einen Umsatz: alle Felder lesbar, schreibbar nur die freigegebenen (Sachkonto,
 * aufbereiteter Verwendungszweck mit SEPA-Angaben). Die Felder des Fingerprints (Datum, Betrag, Gegenpartei, Zweck …)
 * lassen sich nicht ändern.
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

    /** E-Mail-Adresse der Gegenpartei (PSD2, z. B. PayPal), sonst {@code null}. */
    public String counterpartyEmail() {
        return entry.getCounterpartyEmail();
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

    /** Originalzeilen des Verwendungszwecks (MT940), sonst {@code null}. */
    public List<String> purposeLines() {
        String lines = entry.getPurposeLines();
        return lines == null ? null : List.of(lines.split("\n", -1));
    }

    /** Aufbereiteter Verwendungszweck oder {@code null}, solange kein Filter ihn gesetzt hat. */
    public String displayPurpose() {
        return entry.getDisplayPurpose();
    }

    /** Buchungsreferenz der Bank (bei Amazon die Bestellnummern), sonst {@code null}. */
    public String bankReference() {
        return entry.getBankReference();
    }

    /** Setzt nur den aufbereiteten Verwendungszweck (nicht als von Hand bearbeitet; auf 2000 Zeichen gekürzt). */
    public void setDisplayPurpose(String text) {
        entry.setDisplayPurpose(cut(text, 2000));
    }

    /** Verwendungszweck von Hand bearbeitet: Filter lassen den aufbereiteten Text unverändert. */
    public boolean purposeEdited() {
        return entry.isPurposeEdited();
    }

    /** Aufbereiteter Verwendungszweck und SEPA-Angaben, wie zuletzt gesetzt. */
    public SepaPurpose purposeDetails() {
        return new SepaPurpose(entry.getDisplayPurpose(), entry.getEndToEndRef(), entry.getCustomerRef(),
                entry.getMandateRef(), entry.getCreditorId(), entry.getUltimateDebtor(), entry.getUltimateCreditor());
    }

    /** Setzt den aufbereiteten Verwendungszweck und die SEPA-Angaben (auf die Spaltenlängen gekürzt). */
    public void setPurposeDetails(SepaPurpose details) {
        entry.setDisplayPurpose(cut(details.text(), 2000));
        entry.setEndToEndRef(cut(details.endToEndRef(), 140));
        entry.setCustomerRef(cut(details.customerRef(), 140));
        entry.setMandateRef(cut(details.mandateRef(), 140));
        entry.setCreditorId(cut(details.creditorId(), 140));
        entry.setUltimateDebtor(cut(details.ultimateDebtor(), 140));
        entry.setUltimateCreditor(cut(details.ultimateCreditor(), 140));
    }

    /**
     * Ersetzt den aufbereiteten Verwendungszweck wie eine Änderung von Hand (Regel des Import-Filters): danach gilt er
     * als bearbeitet, „Verwendungszweck aufbereiten“ überschreibt ihn nicht mehr. SEPA-Angaben und Original bleiben.
     */
    public void setEditedPurpose(String text) {
        entry.setDisplayPurpose(cut(text, 2000));
        entry.setPurposeEdited(true);
    }

    private static String cut(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }

    /** Alles, was Filter schreiben dürfen; zum Vergleich vor und nach einem Filterlauf. */
    public State state() {
        return new State(purposeDetails(), entry.isPurposeEdited(), entry.getLedgerAccountNumber());
    }

    /** Schreibbarer Zustand eines Umsatzes (siehe {@link #state()}). */
    public record State(SepaPurpose purpose, boolean purposeEdited, String ledgerAccountNumber) {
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
