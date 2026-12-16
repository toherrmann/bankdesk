package de.bankdesk.repo;

import de.bankdesk.domain.ScheduledTransfer;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface ScheduledTransferRepository extends JpaRepository<ScheduledTransfer, Long> {

    List<ScheduledTransfer> findByAccountIdOrderByExecutionDateAscIdAsc(Long accountId);

    @Modifying(flushAutomatically = true)
    @Query("delete from ScheduledTransfer t where t.account.id = :accountId")
    int deleteByAccount(@Param("accountId") Long accountId);
}
