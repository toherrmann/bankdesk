package de.bankdesk.service;

import de.bankdesk.domain.Account;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.LedgerAccount;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.BookingRepository;
import de.bankdesk.repo.LedgerAccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Collectors;

/**
 * Liefert die Umsätze eines Kontos. Gefiltert wird in der Oberfläche über {@link BookingFilter}
 * (FilteredList), weil die Datenmenge eines privaten Kontos klein ist.
 */
@Service
@Transactional(readOnly = true)
public class BookingQueryService {

    private final BookingRepository repository;
    private final AccountRepository accounts;
    private final LedgerAccountRepository ledgerAccounts;
    private final PendingBookingService pendingBookings;

    public BookingQueryService(BookingRepository repository, AccountRepository accounts,
                               LedgerAccountRepository ledgerAccounts, PendingBookingService pendingBookings) {
        this.repository = repository;
        this.accounts = accounts;
        this.ledgerAccounts = ledgerAccounts;
        this.pendingBookings = pendingBookings;
    }

    /**
     * Zuerst die Vormerkungen des letzten Abrufs ({@link PendingBookingService}), dann die gebuchten Umsätze,
     * jeweils neueste zuerst, mit der Bezeichnung des zugeordneten Sachkontos aus dem Kontenplan des Kontos.
     * Ohne Kontenplan bleiben die Bezeichnungen leer. Gebuchte Umsätze tragen den Saldo nach der Buchung
     * ({@link RunningBalance}, über alle Umsätze des Kontos).
     */
    public List<BookingRow> bookings(long accountId) {
        Account account = accounts.findById(accountId).orElse(null);
        Long chartId = account == null || account.getChartOfAccounts() == null ? null
                : account.getChartOfAccounts().getId();
        Map<String, String> names = chartId == null ? new HashMap<>()
                : ledgerAccounts.findByChartOfAccountsIdOrderByNumberAsc(chartId).stream()
                        .collect(Collectors.toMap(LedgerAccount::getNumber, LedgerAccount::getName));
        List<BookingRow> rows = new ArrayList<>(pendingBookings.rows(accountId));
        List<BookingEntry> entries = repository.findByAccountIdOrderByBookingDateDescIdDesc(accountId);
        Map<Long, RunningBalance.Value> balances = RunningBalance.compute(entries.stream()
                .map(entry -> new RunningBalance.Booking(entry.getId(), entry.getBookingDate(), entry.getAmount(),
                        entry.getBalanceAfter()))
                .toList(), account == null ? null : account.getBalance());
        entries.stream()
                .map(entry -> BookingRow.of(entry, names.get(entry.getLedgerAccountNumber()))
                        .withBalance(balances.get(entry.getId())))
                .forEach(rows::add);
        return rows;
    }
}
