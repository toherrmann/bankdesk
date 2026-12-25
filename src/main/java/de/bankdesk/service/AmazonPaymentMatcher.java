package de.bankdesk.service;

import de.bankdesk.domain.AccessType;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.repo.BookingRepository;
import de.bankdesk.service.filter.AmazonPaymentFilter;
import de.bankdesk.service.filter.FilterableBooking;
import de.bankdesk.service.filter.ImportFilterChain;
import de.bankdesk.service.filter.ImportFilterContext;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.stereotype.Service;

import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Ergänzt die Artikel bei Umsätzen anderer Konten, wenn ihre Amazon-Bestellungen erst nach dem Bankabruf bekannt
 * werden (Feature 29b): Nach dem Speichern der Bestellungen laufen für die betroffenen Umsätze alle Import-Filter
 * erneut, damit aufbereiteter Zweck, Artikel ({@link AmazonPaymentFilter}) und Regeln zusammenpassen. Läuft in der
 * Transaktion des Aufrufers, ohne Bankzugriff.
 */
@Slf4j
@Service
public class AmazonPaymentMatcher {

    private final BookingRepository bookings;
    /** Verzögert, weil die Filterkette selbst Amazon-Bestellungen liest. */
    private final ObjectProvider<ImportFilterChain> filters;

    public AmazonPaymentMatcher(BookingRepository bookings, ObjectProvider<ImportFilterChain> filters) {
        this.bookings = bookings;
        this.filters = filters;
    }

    /** @return Anzahl der Umsätze, deren Zweck oder Sachkonto sich geändert hat */
    public int rematch(Set<String> orderIds) {
        if (orderIds.isEmpty()) {
            return 0;
        }
        Map<Long, List<BookingEntry>> byAccount = bookings.findAmazonCandidates(AccessType.AMAZON).stream()
                .filter(entry -> AmazonPaymentFilter.orderIds(new FilterableBooking(entry)).stream()
                        .anyMatch(orderIds::contains))
                .collect(Collectors.groupingBy(entry -> entry.getAccount().getId(), LinkedHashMap::new,
                        Collectors.toList()));
        int changed = 0;
        for (Map.Entry<Long, List<BookingEntry>> account : byAccount.entrySet()) {
            changed += filters.getObject().apply(account.getValue(),
                            new ImportFilterContext(account.getKey(), ImportFilterContext.Trigger.REAPPLY))
                    .values().stream().mapToInt(Integer::intValue).sum();
        }
        if (changed > 0) {
            log.info("Amazon: Artikel bei {} Umsätzen anderer Konten ergänzt.", changed);
        }
        return changed;
    }
}
