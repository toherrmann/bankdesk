package de.bankdesk.repo;

import de.bankdesk.domain.AccountBalance;
import org.springframework.data.jpa.repository.JpaRepository;

import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

public interface AccountBalanceRepository extends JpaRepository<AccountBalance, Long> {

    Optional<AccountBalance> findByAccountIdAndBalanceDate(Long accountId, LocalDate balanceDate);

    /** Saldo-Historie eines Kontos, älteste zuerst. */
    List<AccountBalance> findByAccountIdOrderByBalanceDateAsc(Long accountId);
}
