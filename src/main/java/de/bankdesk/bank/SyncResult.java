package de.bankdesk.bank;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Ergebnis eines Abrufs.
 *
 * @param warnings   Hinweise zu Teilen, die nicht abgerufen werden konnten (z. B. Saldo eines Kontos)
 * @param tanMethod  in der Sitzung verwendetes TAN-Verfahren, falls bekannt
 */
public record SyncResult(List<AccountData> accounts, List<String> warnings, String tanMethod) {

    public SyncResult {
        accounts = List.copyOf(accounts);
        warnings = List.copyOf(warnings);
    }

    /**
     * Ein Konto laut Bank.
     *
     * @param balance  {@code null}, wenn kein Saldo abgerufen wurde oder die Bank keinen liefert
     * @param bookings {@code null}, wenn keine Umsätze abgerufen wurden
     */
    public record AccountData(String iban, String bic, String name, String accountType, String currency,
                              String ownerName, BalanceData balance, List<BookingData> bookings) {
    }

    public record BalanceData(BigDecimal amount, String currency, LocalDateTime timestamp) {
    }

    /** Ein gebuchter Umsatz laut Bank. Negative Beträge sind Ausgänge. */
    public record BookingData(LocalDate bookingDate, LocalDate valueDate, BigDecimal amount, String currency,
                              String counterpartyName, String counterpartyIban, String purpose,
                              String bankReference) {
    }
}
