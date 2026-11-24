package de.bankdesk.repo;

import de.bankdesk.domain.BookingEntry;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface BookingRepository extends JpaRepository<BookingEntry, Long> {

    List<BookingEntry> findByAccountIdOrderByBookingDateDesc(Long accountId);
}
