package de.bankdesk.repo;

import de.bankdesk.domain.Account;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

public interface AccountRepository extends JpaRepository<Account, Long> {

    @EntityGraph(attributePaths = "bankAccess")
    List<Account> findByBankAccessIdOrderByNameAscIbanAsc(Long bankAccessId);

    Optional<Account> findByBankAccessIdAndIban(Long bankAccessId, String iban);

    @EntityGraph(attributePaths = "bankAccess")
    Optional<Account> findWithBankAccessById(Long id);

    @EntityGraph(attributePaths = "bankAccess")
    List<Account> findAllByOrderByBankAccessNameAscNameAscIbanAsc();
}
