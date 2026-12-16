package de.bankdesk.service;

import de.bankdesk.domain.Account;
import de.bankdesk.domain.LedgerAccount;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.LedgerAccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.List;
import java.util.Optional;

/** Lesender Zugriff auf Konten. */
@Service
@Transactional(readOnly = true)
public class AccountService {

    private final AccountRepository repository;
    private final LedgerAccountRepository ledgerAccounts;

    public AccountService(AccountRepository repository, LedgerAccountRepository ledgerAccounts) {
        this.repository = repository;
        this.ledgerAccounts = ledgerAccounts;
    }

    public List<AccountView> accounts(long accessId) {
        return repository.findByBankAccessIdOrderByNameAscIbanAsc(accessId).stream().map(this::view).toList();
    }

    public List<AccountView> allAccounts() {
        return repository.findAllByOrderByBankAccessNameAscNameAscIbanAsc().stream().map(this::view).toList();
    }

    public Optional<AccountView> account(long id) {
        return repository.findWithBankAccessById(id).map(this::view);
    }

    /** Lesemodell mit der Bezeichnung des Sachkontos aus dem Kontenplan des Kontos. */
    private AccountView view(Account account) {
        AccountView view = AccountView.of(account);
        if (view.ledgerAccountNumber() == null || view.chartOfAccountsId() == null) {
            return view;
        }
        return view.withLedgerAccountName(ledgerAccounts
                .findByChartOfAccountsIdAndNumber(view.chartOfAccountsId(), view.ledgerAccountNumber())
                .map(LedgerAccount::getName).orElse(null));
    }
}
