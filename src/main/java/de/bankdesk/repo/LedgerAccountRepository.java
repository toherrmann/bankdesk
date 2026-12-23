package de.bankdesk.repo;

import de.bankdesk.domain.LedgerAccount;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface LedgerAccountRepository extends JpaRepository<LedgerAccount, Long> {

    List<LedgerAccount> findByChartOfAccountsIdOrderByNumberAsc(Long chartOfAccountsId);

    long countByChartOfAccountsId(Long chartOfAccountsId);

    Optional<LedgerAccount> findByChartOfAccountsIdAndNumber(Long chartOfAccountsId, String number);

    /** Sachkonten mit dieser Nummer in allen Kontenplänen, mit Plan. */
    @EntityGraph(attributePaths = "chartOfAccounts")
    List<LedgerAccount> findByNumberOrderByChartOfAccountsNameAsc(String number);

    /** Sachkonten aller Kontenpläne, mit Plan (für die Suche nach Bezeichnung ohne Kontenplan). */
    @EntityGraph(attributePaths = "chartOfAccounts")
    List<LedgerAccount> findAllByOrderByNumberAscChartOfAccountsNameAsc();
}
