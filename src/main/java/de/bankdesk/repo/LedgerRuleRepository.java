package de.bankdesk.repo;

import de.bankdesk.domain.LedgerRule;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface LedgerRuleRepository extends JpaRepository<LedgerRule, Long> {

    /** Alle Regeln in ihrer Reihenfolge, mit Bankkonto (für die Oberfläche). */
    @EntityGraph(attributePaths = {"account", "conditions"})
    List<LedgerRule> findAllByOrderByPositionAscIdAsc();

    /** Aktive Regeln für das Konto: zuerst die nur für dieses Konto, dann die allgemeinen, je nach Position. */
    @EntityGraph(attributePaths = "conditions")
    @Query("select r from LedgerRule r left join r.account a where r.enabled = true "
            + "and (a is null or a.id = :accountId) "
            + "order by case when a is null then 1 else 0 end, r.position, r.id")
    List<LedgerRule> findApplicable(@Param("accountId") Long accountId);

    @Query("select coalesce(max(r.position), 0) from LedgerRule r")
    int findMaxPosition();
}
