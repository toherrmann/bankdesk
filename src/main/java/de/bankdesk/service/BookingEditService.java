package de.bankdesk.service;

import de.bankdesk.domain.BookingEntry;
import de.bankdesk.repo.BookingRepository;
import de.bankdesk.service.filter.FilterableBooking;
import de.bankdesk.service.filter.SepaPurpose;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Bearbeiten eines gespeicherten Umsatzes im Detaildialog: aufbereiteter Verwendungszweck und Sachkonto. Das
 * Original des Verwendungszwecks ({@link BookingEntry#getPurpose()}) bleibt wegen des Fingerprints unverändert.
 */
@Service
public class BookingEditService {

    /** Spaltenlänge von {@code display_purpose}. */
    static final int MAX_PURPOSE = 2000;

    private final BookingRepository bookings;
    private final LedgerAccountService ledgerAccountService;

    public BookingEditService(BookingRepository bookings, LedgerAccountService ledgerAccountService) {
        this.bookings = bookings;
        this.ledgerAccountService = ledgerAccountService;
    }

    /**
     * Speichert Verwendungszweck und Sachkonto. Ein geänderter Zweck gilt als von Hand bearbeitet, der Import-Filter
     * überschreibt ihn danach nicht mehr; ein leerer stellt den automatisch aufbereiteten Text wieder her. Ein leeres
     * Sachkonto entfernt die Zuordnung.
     *
     * @return der Umsatz mit den neuen Werten
     * @throws ValidationException bei ungültiger Sachkontonummer oder zu langem Zweck; dann wird nichts gespeichert
     */
    @Transactional
    public BookingRow update(long bookingId, String purpose, String ledgerAccountInput) {
        String text = purpose == null ? "" : purpose.strip();
        if (text.length() > MAX_PURPOSE) {
            throw new ValidationException(List.of("Der Verwendungszweck darf höchstens " + MAX_PURPOSE
                    + " Zeichen lang sein."));
        }
        LedgerAccountService.normalizeNumber(ledgerAccountInput); // zuerst prüfen, damit nichts halb gespeichert wird
        BookingEntry entry = bookings.findById(bookingId)
                .orElseThrow(() -> new IllegalArgumentException("Umsatz nicht gefunden: " + bookingId));
        if (text.equals(currentPurpose(entry))) {
            // unverändert (Leerraum am Rand zählt nicht): nicht als bearbeitet markieren
        } else if (text.isEmpty()) {
            restoreAutomaticPurpose(entry);
        } else {
            entry.setDisplayPurpose(text);
            entry.setPurposeEdited(true);
        }
        return ledgerAccountService.assign(bookingId, ledgerAccountInput);
    }

    private static String currentPurpose(BookingEntry entry) {
        String current = entry.getDisplayPurpose() == null ? entry.getPurpose() : entry.getDisplayPurpose();
        return current == null ? "" : current.strip();
    }

    /** Wie der Import-Filter „Verwendungszweck aufbereiten“. */
    private static void restoreAutomaticPurpose(BookingEntry entry) {
        entry.setPurposeEdited(false);
        FilterableBooking booking = new FilterableBooking(entry);
        List<String> lines = booking.purposeLines();
        booking.setPurposeDetails(SepaPurpose.parse(lines == null ? entry.getPurpose() : SepaPurpose.joinLines(lines)));
    }
}
