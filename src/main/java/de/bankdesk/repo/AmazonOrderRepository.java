package de.bankdesk.repo;

import de.bankdesk.domain.AmazonOrder;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.Collection;
import java.util.List;

public interface AmazonOrderRepository extends JpaRepository<AmazonOrder, Long> {

    @EntityGraph(attributePaths = "items")
    List<AmazonOrder> findByBankAccessIdAndOrderIdIn(long bankAccessId, Collection<String> orderIds);

    /** Über alle Amazon-Zugänge (Zuordnung zu Umsätzen anderer Konten). */
    @EntityGraph(attributePaths = "items")
    List<AmazonOrder> findByOrderIdIn(Collection<String> orderIds);
}
