package de.bankdesk.service;

import de.bankdesk.domain.Account;
import de.bankdesk.domain.ChartOfAccounts;
import de.bankdesk.domain.Ibans;

import java.math.BigDecimal;
import java.time.LocalDateTime;

/**
 * Lesemodell eines Kontos für die Oberfläche (keine JPA-Entität, kein Lazy Loading). Ohne Kontenplan sind
 * {@code chartOfAccountsId} und {@code chartOfAccountsName} {@code null}.
 */
public record AccountView(long id, long accessId, String accessName, String name, String accountType, String iban,
                          String bic, String currency, String ownerName, BigDecimal balance,
                          LocalDateTime balanceTimestamp, LocalDateTime bookingsFetchedAt,
                          Long chartOfAccountsId, String chartOfAccountsName) {

    /** Muss innerhalb einer Transaktion laufen (Zugang und Kontenplan sind lazy). */
    static AccountView of(Account account) {
        ChartOfAccounts chart = account.getChartOfAccounts();
        return new AccountView(account.getId(), account.getBankAccess().getId(), account.getBankAccess().getName(),
                account.getName(), account.getAccountType(), account.getIban(), account.getBic(),
                account.getCurrency(), account.getOwnerName(), account.getBalance(), account.getBalanceTimestamp(),
                account.getBookingsFetchedAt(), chart == null ? null : chart.getId(),
                chart == null ? null : chart.getName());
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
