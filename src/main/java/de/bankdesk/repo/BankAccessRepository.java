package de.bankdesk.repo;

import de.bankdesk.domain.BankAccess;
import org.springframework.data.jpa.repository.JpaRepository;

public interface BankAccessRepository extends JpaRepository<BankAccess, Long> {
}
