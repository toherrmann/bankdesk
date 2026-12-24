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
 * {@code chartOfAccountsId} und {@code chartOfAccountsName} {@code null}. Konten ohne IBAN (Kreditkarten) haben
 * {@code iban == null} und eine {@code accountNumber}. {@code ledgerAccountNumber} ist das Sachkonto des Bankkontos
 * (Gegenkonto im DATEV-Export), {@code ledgerAccountName} seine Bezeichnung im Kontenplan, nur aus
 * {@link AccountService}.
 */
public record AccountView(long id, long accessId, String accessName, String name, String accountType, String iban,
                          String bic, String currency, String ownerName, BigDecimal balance,
                          LocalDateTime balanceTimestamp, LocalDateTime bookingsFetchedAt,
                          Long chartOfAccountsId, String chartOfAccountsName, Set<String> allowedJobs,
                          String accountNumber, String ledgerAccountNumber, String ledgerAccountName) {

    /** Ohne Sachkonto des Bankkontos. */
    public AccountView(long id, long accessId, String accessName, String name, String accountType, String iban,
                       String bic, String currency, String ownerName, BigDecimal balance,
                       LocalDateTime balanceTimestamp, LocalDateTime bookingsFetchedAt,
                       Long chartOfAccountsId, String chartOfAccountsName, Set<String> allowedJobs,
                       String accountNumber) {
        this(id, accessId, accessName, name, accountType, iban, bic, currency, ownerName, balance, balanceTimestamp,
                bookingsFetchedAt, chartOfAccountsId, chartOfAccountsName, allowedJobs, accountNumber, null, null);
    }

    /** Mit der Bezeichnung des Sachkontos aus dem Kontenplan (nur {@link AccountService} schlägt sie nach). */
    AccountView withLedgerAccountName(String name) {
        return new AccountView(id, accessId, accessName, this.name, accountType, iban, bic, currency, ownerName,
                balance, balanceTimestamp, bookingsFetchedAt, chartOfAccountsId, chartOfAccountsName, allowedJobs, accountNumber,
                ledgerAccountNumber, name);
    }

    /** Sachkonto für die Anzeige: Nummer und Bezeichnung, z. B. {@code 1800 Bank}; leer ohne Sachkonto. */
    public String ledgerAccountLabel() {
        if (ledgerAccountNumber == null) {
            return "";
        }
        return ledgerAccountName == null ? ledgerAccountNumber : ledgerAccountNumber + " " + ledgerAccountName;
    }

    /** Konto mit IBAN. */
    public AccountView(long id, long accessId, String accessName, String name, String accountType, String iban,
                       String bic, String currency, String ownerName, BigDecimal balance,
                       LocalDateTime balanceTimestamp, LocalDateTime bookingsFetchedAt,
                       Long chartOfAccountsId, String chartOfAccountsName, Set<String> allowedJobs) {
        this(id, accessId, accessName, name, accountType, iban, bic, currency, ownerName, balance, balanceTimestamp,
                bookingsFetchedAt, chartOfAccountsId, chartOfAccountsName, allowedJobs, null);
    }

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

    /** Depot (Wertpapiere statt Geldumsätze, siehe {@link de.bankdesk.bank.BankJobs#isDepot}). */
    public boolean isDepot() {
        return de.bankdesk.bank.BankJobs.isDepot(allowedJobs);
    }

    /** Muss innerhalb einer Transaktion laufen (Zugang und Kontenplan sind lazy). */
    static AccountView of(Account account) {
        ChartOfAccounts chart = account.getChartOfAccounts();
        return new AccountView(account.getId(), account.getBankAccess().getId(), account.getBankAccess().getName(),
                account.getName(), account.getAccountType(), account.getIban(), account.getBic(),
                account.getCurrency(), account.getOwnerName(), account.getBalance(), account.getBalanceTimestamp(),
                account.getBookingsFetchedAt(), chart == null ? null : chart.getId(),
                chart == null ? null : chart.getName(), jobs(account.getAllowedJobs()), account.getAccountNumber(),
                account.getLedgerAccountNumber(), null);
    }

    private static Set<String> jobs(String allowedJobs) {
        return allowedJobs == null ? null : Arrays.stream(allowedJobs.split(","))
                .map(String::strip).filter(job -> !job.isEmpty()).collect(Collectors.toUnmodifiableSet());
    }

    /** IBAN, sonst Kontonummer (Kreditkarte: Kartennummer); nie {@code null}. */
    public String identifier() {
        return Account.identifier(iban, accountNumber);
    }

    /**
     * {@link #identifier()} für die Anzeige: IBAN und Kartennummern in Vierergruppen, andere Kennungen (PSD2-Konten
     * ohne IBAN, z. B. die E-Mail-Adresse bei PayPal) unverändert.
     */
    public String formattedIdentifier() {
        String identifier = identifier();
        if (iban == null && !identifier.replace(" ", "").matches("\\d+")) {
            return identifier;
        }
        return Ibans.format(identifier);
    }

    /** Bezeichnung, sonst Kontoart, sonst IBAN bzw. Kontonummer. */
    public String displayName() {
        if (name != null && !name.isBlank()) {
            return name;
        }
        if (accountType != null && !accountType.isBlank()) {
            return accountType;
        }
        return formattedIdentifier();
    }

    @Override
    public String toString() {
        String identifier = formattedIdentifier();
        return identifier.isEmpty() ? displayName() : displayName() + " · " + identifier;
    }
}
