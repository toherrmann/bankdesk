package de.bankdesk.service.filter;

import de.bankdesk.domain.BookingEntry;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Wendet alle {@link ImportFilter}-Beans in ihrer {@code @Order}-Reihenfolge an. Scheitert ein Filter, wird das
 * geloggt (ohne Umsatzinhalte) und die übrigen laufen weiter: ein Filter darf Abruf oder Import nicht verhindern.
 */
@Slf4j
@Service
public class ImportFilterChain {

    private final List<ImportFilter> filters;

    @Autowired
    public ImportFilterChain(ObjectProvider<ImportFilter> filters) {
        this(filters.orderedStream().toList());
    }

    ImportFilterChain(List<ImportFilter> filters) {
        this.filters = List.copyOf(filters);
    }

    /** Die Filter in ihrer Reihenfolge. */
    public List<ImportFilter> filters() {
        return filters;
    }

    /**
     * Bearbeitet die (noch nicht oder schon gespeicherten) Umsätze eines Kontos.
     *
     * @return je Filter (Bezeichnung, in Reihenfolge) die Anzahl geänderter Umsätze
     */
    public Map<String, Integer> apply(List<BookingEntry> entries, ImportFilterContext context) {
        Map<String, Integer> changed = new LinkedHashMap<>();
        if (entries.isEmpty()) {
            return changed;
        }
        List<FilterableBooking> bookings = entries.stream().map(FilterableBooking::new).toList();
        for (ImportFilter filter : filters) {
            try {
                changed.put(filter.name(), filter.apply(bookings, context));
            } catch (RuntimeException e) {
                log.warn("Import-Filter {} ist für Konto {} fehlgeschlagen ({}); die übrigen Filter laufen weiter.",
                        filter.id(), context.accountId(), context.trigger(), e);
            }
        }
        return changed;
    }
}
