package de.bankdesk.repo;

import de.bankdesk.domain.Transfer;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;

public interface TransferRepository extends JpaRepository<Transfer, Long> {

    List<Transfer> findByAccountIdOrderByCreatedAtDesc(Long accountId);
}
