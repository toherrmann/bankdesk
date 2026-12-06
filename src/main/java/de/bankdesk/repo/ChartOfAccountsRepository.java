package de.bankdesk.repo;

import de.bankdesk.domain.ChartOfAccounts;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;
import java.util.Optional;

public interface ChartOfAccountsRepository extends JpaRepository<ChartOfAccounts, Long> {

    List<ChartOfAccounts> findAllByOrderByNameAsc();

    Optional<ChartOfAccounts> findByName(String name);

    Optional<ChartOfAccounts> findByNameIgnoreCase(String name);

    /**
     * Löscht einen Kontenplan per Bulk-Delete, damit die Datenbank-Regeln greifen: Sachkonten werden
     * mitgelöscht (ON DELETE CASCADE), Konten verlieren nur den Bezug (ON DELETE SET NULL).
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from ChartOfAccounts c where c.id = :id")
    int deleteWithDependentsById(@Param("id") Long id);
}
