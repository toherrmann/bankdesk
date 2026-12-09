package de.bankdesk.service;

import de.bankdesk.domain.Account;
import de.bankdesk.domain.ChartOfAccounts;
import de.bankdesk.domain.Ibans;

import java.math.BigDecimal;
import java.time.LocalDateTime;
import java.util.Arrays;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Lesemodell eines Kontos für die Oberfläche (keine JPA-Entität, kein Lazy Loading). Ohne Kontenplan sind
 * {@code chartOfAccountsId} und {@code chartOfAccountsName} {@code null}.
 */
public record AccountView(long id, long accessId, String accessName, String name, String accountType, String iban,
                          String bic, String currency, String ownerName, BigDecimal balance,
                          LocalDateTime balanceTimestamp, LocalDateTime bookingsFetchedAt,
                          Long chartOfAccountsId, String chartOfAccountsName, Set<String> allowedJobs) {

    /** Ohne Angabe der freigeschalteten Geschäftsvorfälle (unbekannt). */
    public AccountView(long id, long accessId, String accessName, String name, String accountType, String iban,
                       String bic, String currency, String ownerName, BigDecimal balance,
                       LocalDateTime balanceTimestamp, LocalDateTime bookingsFetchedAt,
                       Long chartOfAccountsId, String chartOfAccountsName) {
        this(id, accessId, accessName, name, accountType, iban, bic, currency, ownerName, balance, balanceTimestamp,
                bookingsFetchedAt, chartOfAccountsId, chartOfAccountsName, null);
    }

    /**
     * Erlaubt die Bank den Geschäftsvorfall (Segmentcode aus {@link de.bankdesk.bank.BankJobs}) für dieses Konto?
     * Unbekannt ({@code allowedJobs == null}) gilt als erlaubt; dann entscheidet die Bank beim Auftrag.
     */
    public boolean allows(String job) {
        return allowedJobs == null || allowedJobs.contains(job);
    }

    /** Muss innerhalb einer Transaktion laufen (Zugang und Kontenplan sind lazy). */
    static AccountView of(Account account) {
        ChartOfAccounts chart = account.getChartOfAccounts();
        return new AccountView(account.getId(), account.getBankAccess().getId(), account.getBankAccess().getName(),
                account.getName(), account.getAccountType(), account.getIban(), account.getBic(),
                account.getCurrency(), account.getOwnerName(), account.getBalance(), account.getBalanceTimestamp(),
                account.getBookingsFetchedAt(), chart == null ? null : chart.getId(),
                chart == null ? null : chart.getName(), jobs(account.getAllowedJobs()));
    }

    private static Set<String> jobs(String allowedJobs) {
        return allowedJobs == null ? null : Arrays.stream(allowedJobs.split(","))
                .map(String::strip).filter(job -> !job.isEmpty()).collect(Collectors.toUnmodifiableSet());
    }

    /** Bezeichnung, sonst Kontoart, sonst IBAN. */
    public String displayName() {
        if (name != null && !name.isBlank()) {
            return name;
        }
        if (accountType != null && !accountType.isBlank()) {
            return accountType;
        }
        return Ibans.format(iban);
    }

    @Override
    public String toString() {
        return displayName() + " · " + Ibans.format(iban);
    }
}
