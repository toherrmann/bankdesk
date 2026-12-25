package de.bankdesk.service;

import de.bankdesk.bank.SyncResult.BookingData;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.BookingSource;
import de.bankdesk.service.filter.SepaPurpose;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Lesemodell eines Umsatzes für die Tabelle. {@code ledgerAccountName} ist die Bezeichnung des
 * zugeordneten Sachkontos aus dem Kontenplan, {@code null}, wenn keins zugeordnet oder die Nummer unbekannt ist;
 * {@code source} die Herkunft (Bankabruf oder CSV-Import). {@code pending} kennzeichnet eine Vormerkung der
 * Bank: nicht gespeichert, {@code id} 0, kein Sachkonto (siehe {@link PendingBookingService}).
 * {@code purposeDetails} ist der aufbereitete Verwendungszweck mit den SEPA-Angaben (Import-Filter
 * „Verwendungszweck aufbereiten“), {@code null}, solange er nicht gelaufen ist; {@code purpose} das Original.
 * {@code balance} ist der Saldo des Kontos nach der Buchung ({@link RunningBalance}), {@code null} bei Vormerkungen
 * oder wenn er sich nicht bestimmen lässt. {@code counterpartyEmail}: E-Mail-Adresse der Gegenpartei (PSD2, z. B.
 * PayPal), sonst {@code null}.
 */
public record BookingRow(long id, LocalDate bookingDate, LocalDate valueDate, BigDecimal amount, String currency,
                         String counterparty, String counterpartyIban, String purpose, String category,
                         String bankReference, String ledgerAccountNumber, String ledgerAccountName,
                         BookingSource source, boolean pending, SepaPurpose purposeDetails,
                         RunningBalance.Value balance, String counterpartyEmail) {

    /** Ohne E-Mail-Adresse der Gegenpartei. */
    public BookingRow(long id, LocalDate bookingDate, LocalDate valueDate, BigDecimal amount, String currency,
                      String counterparty, String counterpartyIban, String purpose, String category,
                      String bankReference, String ledgerAccountNumber, String ledgerAccountName,
                      BookingSource source, boolean pending, SepaPurpose purposeDetails,
                      RunningBalance.Value balance) {
        this(id, bookingDate, valueDate, amount, currency, counterparty, counterpartyIban, purpose, category,
                bankReference, ledgerAccountNumber, ledgerAccountName, source, pending, purposeDetails, balance, null);
    }

    /** Ohne Saldo. */
    public BookingRow(long id, LocalDate bookingDate, LocalDate valueDate, BigDecimal amount, String currency,
                      String counterparty, String counterpartyIban, String purpose, String category,
                      String bankReference, String ledgerAccountNumber, String ledgerAccountName,
                      BookingSource source, boolean pending, SepaPurpose purposeDetails) {
        this(id, bookingDate, valueDate, amount, currency, counterparty, counterpartyIban, purpose, category,
                bankReference, ledgerAccountNumber, ledgerAccountName, source, pending, purposeDetails, null);
    }

    /** Mit Saldo nach der Buchung. */
    public BookingRow withBalance(RunningBalance.Value value) {
        return new BookingRow(id, bookingDate, valueDate, amount, currency, counterparty, counterpartyIban, purpose,
                category, bankReference, ledgerAccountNumber, ledgerAccountName, source, pending, purposeDetails,
                value, counterpartyEmail);
    }

    /** Ohne aufbereiteten Verwendungszweck. */
    public BookingRow(long id, LocalDate bookingDate, LocalDate valueDate, BigDecimal amount, String currency,
                      String counterparty, String counterpartyIban, String purpose, String category,
                      String bankReference, String ledgerAccountNumber, String ledgerAccountName,
                      BookingSource source, boolean pending) {
        this(id, bookingDate, valueDate, amount, currency, counterparty, counterpartyIban, purpose, category,
                bankReference, ledgerAccountNumber, ledgerAccountName, source, pending, null);
    }

    /** Gebuchter Umsatz ohne aufbereiteten Verwendungszweck. */
    public BookingRow(long id, LocalDate bookingDate, LocalDate valueDate, BigDecimal amount, String currency,
                      String counterparty, String counterpartyIban, String purpose, String category,
                      String bankReference, String ledgerAccountNumber, String ledgerAccountName,
                      BookingSource source) {
        this(id, bookingDate, valueDate, amount, currency, counterparty, counterpartyIban, purpose, category,
                bankReference, ledgerAccountNumber, ledgerAccountName, source, false, null);
    }

    /** Ohne Sachkonto (nach „Sachkonten löschen“). */
    public BookingRow withoutLedgerAccount() {
        return new BookingRow(id, bookingDate, valueDate, amount, currency, counterparty, counterpartyIban, purpose,
                category, bankReference, null, null, source, pending, purposeDetails, balance, counterpartyEmail);
    }

    /** Verwendungszweck für die Anzeige: aufbereitet, sonst das Original. */
    public String displayPurpose() {
        return purposeDetails == null ? purpose : purposeDetails.text();
    }

    static BookingRow of(BookingEntry entry, String ledgerAccountName) {
        SepaPurpose details = entry.getDisplayPurpose() == null ? null
                : new SepaPurpose(entry.getDisplayPurpose(), entry.getEndToEndRef(), entry.getCustomerRef(),
                        entry.getMandateRef(), entry.getCreditorId(), entry.getUltimateDebtor(),
                        entry.getUltimateCreditor());
        return new BookingRow(entry.getId(), entry.getBookingDate(), entry.getValueDate(), entry.getAmount(),
                entry.getCurrency(), entry.getCounterparty(), entry.getCounterpartyIban(), entry.getPurpose(),
                entry.getCategory(), entry.getBankReference(), entry.getLedgerAccountNumber(), ledgerAccountName,
                entry.getSource(), false, details, null, entry.getCounterpartyEmail());
    }

    /**
     * Vormerkung der Bank; ohne Währung gilt {@code accountCurrency}. Vormerkungen werden nicht gespeichert und
     * laufen nicht durch die Import-Filter; der Verwendungszweck wird hier direkt aufbereitet.
     */
    static BookingRow pending(BookingData data, String accountCurrency) {
        SepaPurpose details = SepaPurpose.parse(data.purposeLines() == null ? data.purpose()
                : SepaPurpose.joinLines(data.purposeLines()));
        return new BookingRow(0, data.bookingDate(), data.valueDate(), data.amount(),
                data.currency() != null ? data.currency() : accountCurrency, data.counterpartyName(),
                data.counterpartyIban(), data.purpose(), null, data.bankReference(), null, null,
                BookingSource.BANK, true, details, null, data.counterpartyEmail());
    }
}
