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
     * <p>Gezählt wird je Umsatz nur, was sich durch den ganzen Lauf geändert hat, beim letzten Filter, der ihn geändert
     * hat. Filter, die nacheinander dasselbe Feld setzen (z. B. „Verwendungszweck aufbereiten“ und die Amazon-Artikel),
     * zählen so bei einem erneuten Lauf nicht mehr mit, obwohl sich nichts ändert (vorher meldete „Regel anwenden“
     * jedes Mal alle Amazon-Umsätze).
     *
     * @return je Filter (Bezeichnung, in Reihenfolge) die Anzahl geänderter Umsätze
     */
    public Map<String, Integer> apply(List<BookingEntry> entries, ImportFilterContext context) {
        Map<String, Integer> changed = new LinkedHashMap<>();
        if (entries.isEmpty()) {
            return changed;
        }
        List<FilterableBooking> bookings = entries.stream().map(FilterableBooking::new).toList();
        List<FilterableBooking.State> initial = states(bookings);
        String[] lastChanger = new String[bookings.size()];
        for (ImportFilter filter : filters) {
            List<FilterableBooking.State> before = states(bookings);
            try {
                filter.apply(bookings, context);
                changed.put(filter.name(), 0);
            } catch (RuntimeException e) {
                log.warn("Import-Filter {} ist für Konto {} fehlgeschlagen ({}); die übrigen Filter laufen weiter.",
                        filter.id(), context.accountId(), context.trigger(), e);
            }
            for (int i = 0; i < bookings.size(); i++) {
                if (!bookings.get(i).state().equals(before.get(i))) {
                    lastChanger[i] = filter.name();
                }
            }
        }
        for (int i = 0; i < bookings.size(); i++) {
            if (lastChanger[i] != null && !bookings.get(i).state().equals(initial.get(i))) {
                changed.merge(lastChanger[i], 1, Integer::sum);
            }
        }
        return changed;
    }

    private static List<FilterableBooking.State> states(List<FilterableBooking> bookings) {
        return bookings.stream().map(FilterableBooking::state).toList();
    }
}
