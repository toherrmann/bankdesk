package de.bankdesk.repo;

import de.bankdesk.domain.BankAccess;
import org.springframework.data.jpa.repository.JpaRepository;
import org.springframework.data.jpa.repository.Modifying;
import org.springframework.data.jpa.repository.Query;
import org.springframework.data.repository.query.Param;

import java.util.List;

public interface BankAccessRepository extends JpaRepository<BankAccess, Long> {

    List<BankAccess> findAllByOrderByNameAscIdAsc();

    /** Nutzt noch ein Zugang diese Enable-Banking-Application (und damit ihren Schlüssel im Schlüsselbund)? */
    boolean existsByPsd2ApplicationId(String applicationId);

    /**
     * Löscht den Zugang direkt in der Datenbank; Konten, Umsätze und Überweisungen entfernt die
     * Datenbank per ON DELETE CASCADE. Der Persistenzkontext wird danach geleert, damit keine
     * veralteten Konten darin bleiben.
     */
    @Modifying(flushAutomatically = true, clearAutomatically = true)
    @Query("delete from BankAccess a where a.id = :id")
    int deleteWithDependentsById(@Param("id") Long id);
}
