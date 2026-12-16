package de.bankdesk.repo;

import de.bankdesk.domain.StandingOrder;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface StandingOrderRepository extends JpaRepository<StandingOrder, Long> {

    List<StandingOrder> findByAccountIdOrderByRecipientNameAscIdAsc(Long accountId);

    @Modifying(flushAutomatically = true)
    @Query("delete from StandingOrder o where o.account.id = :accountId")
    int deleteByAccount(@Param("accountId") Long accountId);
}
