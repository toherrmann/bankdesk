package de.bankdesk.repo;

import de.bankdesk.domain.BookingEntry;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.Collection;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface BookingRepository extends JpaRepository<BookingEntry, Long> {

    List<BookingEntry> findByAccountIdOrderByBookingDateDescIdDesc(Long accountId);

    /**
     * Umsätze anderer Konten als Amazon, in denen eine Amazon-Bestellnummer stehen kann (Bestellnummer-Form oder
     * „Amazon“/„AMZN“ im Zweck oder bei der Gegenpartei); genau prüft der Aufrufer.
     */
    @Query("select b from BookingEntry b where b.account.bankAccess.accessType <> :amazon and ("
            + "b.purpose like '%-_______-_______%' or upper(b.purpose) like '%AMAZON%' "
            + "or upper(b.purpose) like '%AMZN%' or upper(b.counterparty) like '%AMAZON%') "
            + "order by b.account.id, b.bookingDate desc, b.id desc")
    List<BookingEntry> findAmazonCandidates(@Param("amazon") de.bankdesk.domain.AccessType amazon);

    @Query("select b.fingerprint from BookingEntry b where b.account.id = :accountId")
    Set<String> findFingerprintsByAccountId(@Param("accountId") Long accountId);

    List<BookingEntry> findByAccountIdAndFingerprintIn(Long accountId, Collection<String> fingerprints);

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
