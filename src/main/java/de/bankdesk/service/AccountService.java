package de.bankdesk.service;

import de.bankdesk.repo.AccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/** Lesender Zugriff auf Konten. */
@Service
@Transactional(readOnly = true)
public class AccountService {

    private final AccountRepository repository;

    public AccountService(AccountRepository repository) {
        this.repository = repository;
    }

    public List<AccountView> accounts(long accessId) {
        return repository.findByBankAccessIdOrderByNameAscIbanAsc(accessId).stream().map(AccountView::of).toList();
    }

    public List<AccountView> allAccounts() {
        return repository.findAllByOrderByBankAccessNameAscNameAscIbanAsc().stream().map(AccountView::of).toList();
    }

    public Optional<AccountView> account(long id) {
        return repository.findWithBankAccessById(id).map(AccountView::of);
    }
}
