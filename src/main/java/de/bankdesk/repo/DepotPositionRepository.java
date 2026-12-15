package de.bankdesk.repo;

import de.bankdesk.domain.DepotPosition;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;

public interface DepotPositionRepository extends JpaRepository<DepotPosition, Long> {

    /** Stichtage des Depots, neuester zuerst. */
    @Query("select distinct p.snapshotDate from DepotPosition p where p.account.id = :accountId "
            + "order by p.snapshotDate desc")
    List<LocalDate> findSnapshotDates(@Param("accountId") Long accountId);

    List<DepotPosition> findByAccountIdAndSnapshotDateOrderByNameAscIdAsc(Long accountId, LocalDate snapshotDate);

    @Modifying(flushAutomatically = true, clearAutomatically = false)
    @Query("delete from DepotPosition p where p.account.id = :accountId and p.snapshotDate = :date")
    int deleteSnapshot(@Param("accountId") Long accountId, @Param("date") LocalDate date);
}
