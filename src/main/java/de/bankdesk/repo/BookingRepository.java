package de.bankdesk.repo;

import de.bankdesk.domain.BookingEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface BookingRepository extends JpaRepository<BookingEntry, Long> {

    List<BookingEntry> findByAccountIdOrderByBookingDateDescIdDesc(Long accountId);

    /** Umsätze des Kontos ohne Sachkonto (für das nachträgliche Anwenden der Import-Filter). */
    List<BookingEntry> findByAccountIdAndLedgerAccountNumberIsNull(Long accountId);

    @Query("select b.fingerprint from BookingEntry b where b.account.id = :accountId")
    Set<String> findFingerprintsByAccountId(@Param("accountId") Long accountId);

    /** Alle Buchungstage des Kontos (gleich welcher Quelle). */
    @Query("select distinct b.bookingDate from BookingEntry b where b.account.id = :accountId")
    Set<LocalDate> findBookingDates(@Param("accountId") Long accountId);

    /** Buchungstage des Kontos mit importierten Umsätzen. */
    @Query("select distinct b.bookingDate from BookingEntry b where b.account.id = :accountId "
            + "and b.source = de.bankdesk.domain.BookingSource.IMPORT")
    Set<LocalDate> findImportedBookingDates(@Param("accountId") Long accountId);

    @Query("select max(b.bookingDate) from BookingEntry b where b.account.id = :accountId")
    Optional<LocalDate> findLatestBookingDate(@Param("accountId") Long accountId);
}
