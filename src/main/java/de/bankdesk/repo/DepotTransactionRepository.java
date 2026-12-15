package de.bankdesk.repo;

import de.bankdesk.domain.DepotTransaction;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;
import java.util.Set;

public interface DepotTransactionRepository extends JpaRepository<DepotTransaction, Long> {

    List<DepotTransaction> findByAccountIdOrderByTradeDateDescIdDesc(Long accountId);

    @Query("select t.fingerprint from DepotTransaction t where t.account.id = :accountId")
    Set<String> findFingerprintsByAccountId(@Param("accountId") Long accountId);

    @Query("select max(t.tradeDate) from DepotTransaction t where t.account.id = :accountId")
    Optional<LocalDate> findLatestTradeDate(@Param("accountId") Long accountId);
}
