package de.bankdesk.service;

import java.math.BigDecimal;
import java.util.List;

/**
 * Ergebnis eines Abrufs für die Anzeige.
 *
 * @param accountResults Ergebnis je abgerufenem Konto (z. B. für die Zusammenfassung des Kontenrundrufs)
 */
public record SyncSummary(int accounts, int newAccounts, int newBookings, List<String> warnings,
                          List<AccountResult> accountResults) {

    public SyncSummary {
        warnings = List.copyOf(warnings);
        accountResults = List.copyOf(accountResults);
    }

    /** Ohne Angaben je Konto. */
    public SyncSummary(int accounts, int newAccounts, int newBookings, List<String> warnings) {
        this(accounts, newAccounts, newBookings, warnings, List.of());
    }

    /** Dieselbe Zusammenfassung mit anderen Hinweisen. */
    public SyncSummary withWarnings(List<String> otherWarnings) {
        return new SyncSummary(accounts, newAccounts, newBookings, otherWarnings, accountResults);
    }

    /**
     * Ergebnis für ein Konto.
     *
     * @param balance         Saldo laut Bank oder {@code null}, wenn keiner geliefert wurde
     * @param newBookings     neu gespeicherte Umsätze oder {@code null}, wenn keine Umsätze abgerufen wurden
     * @param pendingBookings vorgemerkte Umsätze (nicht gespeichert)
     * @param depot           Depot: {@code newBookings} zählt Wertpapierumsätze, {@code balance} ist der Depotwert
     */
    public record AccountResult(String iban, String name, boolean newAccount, BigDecimal balance, String currency,
                                Integer newBookings, int pendingBookings, boolean depot) {

        /** Kein Depot. */
        public AccountResult(String iban, String name, boolean newAccount, BigDecimal balance, String currency,
                             Integer newBookings, int pendingBookings) {
            this(iban, name, newAccount, balance, currency, newBookings, pendingBookings, false);
        }
    }
}
