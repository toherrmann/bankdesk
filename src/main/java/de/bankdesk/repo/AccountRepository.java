package de.bankdesk.repo;

import de.bankdesk.domain.Account;
import org.springframework.data.jpa.repository.EntityGraph;
import org.springframework.data.jpa.repository.JpaRepository;

import java.util.List;
import java.util.Optional;

/**
 * Die Leseabfragen laden Zugang und Kontenplan mit, weil {@code AccountView.of} beide braucht und auch
 * außerhalb einer Transaktion aufgerufen wird (z. B. in {@code TransferService.prepare}).
 */
public interface AccountRepository extends JpaRepository<Account, Long> {

    @EntityGraph(attributePaths = {"bankAccess", "chartOfAccounts"})
    List<Account> findByBankAccessIdOrderByNameAscIbanAsc(Long bankAccessId);

    Optional<Account> findByBankAccessIdAndIban(Long bankAccessId, String iban);

    Optional<Account> findByBankAccessIdAndAccountNumber(Long bankAccessId, String accountNumber);

    @EntityGraph(attributePaths = {"bankAccess", "chartOfAccounts"})
    Optional<Account> findWithBankAccessById(Long id);

    @EntityGraph(attributePaths = {"bankAccess", "chartOfAccounts"})
    List<Account> findAllByOrderByBankAccessNameAscNameAscIbanAsc();
}
