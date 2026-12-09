package de.bankdesk.service;

import de.bankdesk.domain.Account;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.BookingRepository;
import de.bankdesk.service.filter.ImportFilterChain;
import de.bankdesk.service.filter.ImportFilterContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Wendet die Import-Filter nachträglich auf alle vorhandenen Umsätze an. */
@Slf4j
@Service
@Transactional
public class ImportFilterService {

    private final AccountRepository accounts;
    private final BookingRepository bookings;
    private final ImportFilterChain filters;

    public ImportFilterService(AccountRepository accounts, BookingRepository bookings, ImportFilterChain filters) {
        this.accounts = accounts;
        this.bookings = bookings;
        this.filters = filters;
    }

    /**
     * Wendet alle Import-Filter auf alle gespeicherten Umsätze an (Anlass {@code REAPPLY}). Die Filter entscheiden
     * selbst, was sie ändern (die Sachkonten-Regeln z. B. nur Umsätze ohne Sachkonto).
     *
     * @return je Filter (Bezeichnung, in Reihenfolge) die Anzahl geänderter Umsätze
     */
    public Map<String, Integer> applyToExisting() {
        Map<String, Integer> total = new LinkedHashMap<>();
        filters.filters().forEach(filter -> total.put(filter.name(), 0));
        for (Account account : accounts.findAll()) {
            List<BookingEntry> entries = bookings.findByAccountIdOrderByBookingDateDescIdDesc(account.getId());
            filters.apply(entries, new ImportFilterContext(account.getId(), ImportFilterContext.Trigger.REAPPLY))
                    .forEach((name, count) -> total.merge(name, count, Integer::sum));
        }
        log.info("Import-Filter nachträglich angewendet: {}.", total);
        return total;
    }
}
