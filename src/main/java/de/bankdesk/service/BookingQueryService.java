package de.bankdesk.service;

import de.bankdesk.repo.BookingRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;

/**
 * Liefert die Umsätze eines Kontos. Gefiltert wird in der Oberfläche über {@link BookingFilter}
 * (FilteredList), weil die Datenmenge eines privaten Kontos klein ist.
 */
@Service
@Transactional(readOnly = true)
public class BookingQueryService {

    private final BookingRepository repository;

    public BookingQueryService(BookingRepository repository) {
        this.repository = repository;
    }

    /** Neueste zuerst. */
    public List<BookingRow> bookings(long accountId) {
        return repository.findByAccountIdOrderByBookingDateDescIdDesc(accountId).stream().map(BookingRow::of).toList();
    }
}
