package de.bankdesk.service;

import de.bankdesk.bank.SyncResult.BookingData;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.AccountBalance;
import de.bankdesk.repo.AccountBalanceRepository;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Saldo-Historie ({@link AccountBalance}): je Konto und Tag ein Kontostand. Ein Saldoabruf ersetzt den Wert des
 * Tages; Tagesendstände aus den gelieferten Umsätzen ({@link BookingData#balanceAfter()}) füllen nur Tage ohne Wert.
 * Läuft in der Transaktion des Aufrufers ({@link AccountSyncService}).
 */
@Component
public class BalanceHistory {

    private final AccountBalanceRepository repository;

    public BalanceHistory(AccountBalanceRepository repository) {
        this.repository = repository;
    }

    /** Saldo laut Saldoabruf; ersetzt einen vorhandenen Wert desselben Tages. */
    public void recordBalance(Account account, LocalDate date, BigDecimal amount, String currency,
                              LocalDateTime fetchedAt) {
        AccountBalance balance = repository.findByAccountIdAndBalanceDate(account.getId(), date)
                .orElseGet(() -> newBalance(account, date));
        balance.setAmount(amount);
        balance.setCurrency(currency);
        balance.setFetchedAt(fetchedAt);
        repository.save(balance);
    }

    /**
     * Letzter Saldo je Buchungstag aus den gelieferten Umsätzen (in Lieferreihenfolge), nur für Tage ohne Wert.
     *
     * @return Anzahl neu angelegter Tage
     */
    public int recordDayEnds(Account account, List<BookingData> bookings, String currency, LocalDateTime fetchedAt) {
        Map<LocalDate, BigDecimal> dayEnds = new TreeMap<>();
        for (BookingData booking : bookings) {
            if (booking.bookingDate() != null && booking.balanceAfter() != null) {
                dayEnds.put(booking.bookingDate(), booking.balanceAfter());
            }
        }
        int created = 0;
        for (Map.Entry<LocalDate, BigDecimal> day : dayEnds.entrySet()) {
            if (repository.findByAccountIdAndBalanceDate(account.getId(), day.getKey()).isEmpty()) {
                AccountBalance balance = newBalance(account, day.getKey());
                balance.setAmount(day.getValue());
                balance.setCurrency(currency);
                balance.setFetchedAt(fetchedAt);
                repository.save(balance);
                created++;
            }
        }
        return created;
    }

    private static AccountBalance newBalance(Account account, LocalDate date) {
        AccountBalance balance = new AccountBalance();
        balance.setAccount(account);
        balance.setBalanceDate(date);
        return balance;
    }
}
