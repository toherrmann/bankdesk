package de.bankdesk.repo;

import de.bankdesk.domain.AccountStatement;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface AccountStatementRepository extends JpaRepository<AccountStatement, Long> {

    /** Neueste zuerst; Auszüge ohne Jahr/Nummer nach Zeitraum bzw. Abrufzeit. */
    List<AccountStatement> findByAccountIdOrderByStatementYearDescStatementNumberDescEndDateDescFetchedAtDesc(
            Long accountId);

    boolean existsByAccountIdAndSha256(Long accountId, String sha256);

    /** Auszüge mit noch nicht gesendeter Empfangsquittung. */
    List<AccountStatement> findByAccountIdAndReceiptIsNotNull(Long accountId);
}
