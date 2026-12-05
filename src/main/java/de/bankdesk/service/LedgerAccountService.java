package de.bankdesk.service;

import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.ChartOfAccounts;
import de.bankdesk.domain.LedgerAccount;
import de.bankdesk.repo.BookingRepository;
import de.bankdesk.repo.LedgerAccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.regex.Pattern;

/** Ordnet Umsätzen ein Sachkonto zu; die Bezeichnung kommt aus dem Kontenplan des Bankkontos. */
@Service
@Transactional
public class LedgerAccountService {

    private static final Pattern NUMBER = Pattern.compile("\\d{1,10}");

    private final BookingRepository bookings;
    private final LedgerAccountRepository ledgerAccounts;

    public LedgerAccountService(BookingRepository bookings, LedgerAccountRepository ledgerAccounts) {
        this.bookings = bookings;
        this.ledgerAccounts = ledgerAccounts;
    }

    /**
     * Setzt die Sachkontonummer eines Umsatzes. Leere Eingabe entfernt die Zuordnung. Nummern, die im
     * Kontenplan des Bankkontos fehlen (oder das Konto hat keinen), werden trotzdem gespeichert; die
     * Bezeichnung bleibt dann leer.
     *
     * @return die aktualisierte Zeile
     * @throws ValidationException wenn die Eingabe keine Kontonummer ist
     */
    public BookingRow assign(long bookingId, String input) {
        String number = input == null || input.isBlank() ? null : input.strip();
        if (number != null && !NUMBER.matcher(number).matches()) {
            throw new ValidationException(List.of("Die Kontonummer darf nur aus Ziffern bestehen (höchstens 10)."));
        }
        BookingEntry entry = bookings.findById(bookingId)
                .orElseThrow(() -> new IllegalArgumentException("Umsatz nicht gefunden: " + bookingId));
        entry.setLedgerAccountNumber(number);
        ChartOfAccounts chart = entry.getAccount().getChartOfAccounts();
        String name = number == null || chart == null ? null
                : ledgerAccounts.findByChartOfAccountsIdAndNumber(chart.getId(), number)
                        .map(LedgerAccount::getName).orElse(null);
        return BookingRow.of(entry, name);
    }
}
