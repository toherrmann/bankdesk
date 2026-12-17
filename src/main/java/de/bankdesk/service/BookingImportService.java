package de.bankdesk.service;

import de.bankdesk.domain.Account;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.BookingSource;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.BookingRepository;
import de.bankdesk.service.filter.ImportFilterChain;
import de.bankdesk.service.filter.ImportFilterContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.io.IOException;
import java.nio.file.Path;
import java.time.Clock;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Importiert Umsätze aus einer CSV-Datei in ein Konto. Jeder Buchungstag stammt aus genau einer Quelle:
 * Übernommen werden nur Umsätze von Tagen, an denen das Konto noch keinen Umsatz hat (auch Lücken
 * zwischen vorhandenen Tagen), und nur Tage vor heute, weil ein Export den laufenden Tag unvollständig
 * enthalten kann. Ein Bankabruf überspringt umgekehrt Tage mit importierten Umsätzen
 * ({@link AccountSyncService}). Damit entstehen keine Duplikate, auch wenn Bank und Export Gegenpartei
 * oder Verwendungszweck verschieden aufbereiten.
 */
@Slf4j
@Service
@Transactional
public class BookingImportService {

    /** Was mit einem gelesenen Umsatz beim Import passiert. */
    public enum ImportStatus {
        NEW("neu"),
        DAY_EXISTS("Tag schon vorhanden"),
        NOT_YET("heute oder später");

        private final String label;

        ImportStatus(String label) {
            this.label = label;
        }

        public String label() {
            return label;
        }
    }

    /** Vorschau: Status je Umsatz (gleiche Reihenfolge) und Summen. */
    public record ImportPreview(List<ImportStatus> statuses, int newCount, int skippedCount) {

        public ImportPreview {
            statuses = List.copyOf(statuses);
        }
    }

    /** Ergebnis eines Imports. */
    public record BookingImportResult(int created, int skipped) {
    }

    private final AccountRepository accounts;
    private final BookingRepository bookings;
    private final ImportFilterChain importFilters;
    private final Clock clock;

    public BookingImportService(AccountRepository accounts, BookingRepository bookings,
                                ImportFilterChain importFilters, Clock clock) {
        this.accounts = accounts;
        this.bookings = bookings;
        this.importFilters = importFilters;
        this.clock = clock;
    }

    /**
     * Liest die Datei (ohne Datenbankzugriff).
     *
     * @throws ValidationException wenn die Datei nicht lesbar ist
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public BookingCsvReader.CsvTable read(Path file) {
        try {
            return BookingCsvReader.read(file);
        } catch (IOException e) {
            throw new ValidationException(List.of("Die Datei konnte nicht gelesen werden: " + e.getMessage()));
        }
    }

    @Transactional(readOnly = true)
    public ImportPreview preview(long accountId, List<ImportedBooking> imported) {
        List<ImportStatus> statuses = classify(accountId, imported);
        int created = (int) statuses.stream().filter(status -> status == ImportStatus.NEW).count();
        return new ImportPreview(statuses, created, statuses.size() - created);
    }

    /** Speichert die Umsätze mit Status „neu“ in einer Transaktion; die übrigen werden übersprungen. */
    public BookingImportResult importBookings(long accountId, List<ImportedBooking> imported) {
        Account account = accounts.findById(accountId)
                .orElseThrow(() -> new IllegalArgumentException("Konto nicht gefunden: " + accountId));
        List<ImportStatus> statuses = classify(accountId, imported);
        List<ImportedBooking> fresh = new ArrayList<>();
        for (int i = 0; i < imported.size(); i++) {
            if (statuses.get(i) == ImportStatus.NEW) {
                fresh.add(imported.get(i));
            }
        }
        // Ganze Tage aus einer Datei: die laufende Nummer für inhaltsgleiche Buchungen bleibt stabil.
        List<String> fingerprints = BookingFingerprint.compute(account.identifier(),
                fresh.stream().map(ImportedBooking::toBookingData).toList());
        Set<String> known = new HashSet<>(bookings.findFingerprintsByAccountId(accountId));
        List<BookingEntry> entries = new ArrayList<>();
        for (int i = 0; i < fresh.size(); i++) {
            if (known.add(fingerprints.get(i))) {
                entries.add(toEntry(account, fresh.get(i), fingerprints.get(i)));
            }
        }
        // Import-Filter nach dem Fingerprint; ein Sachkonto aus der Datei bleibt erhalten.
        importFilters.apply(entries, new ImportFilterContext(accountId, ImportFilterContext.Trigger.IMPORT));
        // Chronologisch speichern: Die ID ordnet Umsätze eines Tages für den laufenden Saldo (RunningBalance).
        // Viele Exporte stehen neueste zuerst; die Fingerprints sind schon berechnet und bleiben.
        if (entries.size() > 1
                && entries.getFirst().getBookingDate().isAfter(entries.getLast().getBookingDate())) {
            java.util.Collections.reverse(entries);
        }
        bookings.saveAll(entries);
        log.info("Konto {}: {} Umsätze importiert, {} übersprungen.", accountId, entries.size(),
                imported.size() - entries.size());
        return new BookingImportResult(entries.size(), imported.size() - entries.size());
    }

    private List<ImportStatus> classify(long accountId, List<ImportedBooking> imported) {
        LocalDate today = LocalDate.now(clock);
        Set<LocalDate> existing = bookings.findBookingDates(accountId);
        return imported.stream().map(booking -> {
            if (!booking.bookingDate().isBefore(today)) {
                return ImportStatus.NOT_YET;
            }
            return existing.contains(booking.bookingDate()) ? ImportStatus.DAY_EXISTS : ImportStatus.NEW;
        }).toList();
    }

    private static BookingEntry toEntry(Account account, ImportedBooking booking, String fingerprint) {
        BookingEntry entry = new BookingEntry();
        entry.setAccount(account);
        entry.setBookingDate(booking.bookingDate());
        entry.setValueDate(booking.valueDate());
        entry.setAmount(booking.amount());
        entry.setCurrency(booking.currency());
        entry.setCounterparty(booking.counterparty());
        entry.setCounterpartyIban(booking.counterpartyIban());
        entry.setPurpose(booking.purpose());
        entry.setCategory(booking.category());
        entry.setLedgerAccountNumber(booking.ledgerAccountNumber());
        entry.setBalanceAfter(booking.balanceAfter());
        entry.setFingerprint(fingerprint);
        entry.setSource(BookingSource.IMPORT);
        return entry;
    }
}
