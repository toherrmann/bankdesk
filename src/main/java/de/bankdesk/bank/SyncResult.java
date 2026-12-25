package de.bankdesk.bank;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Set;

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
     * @param bookings        gebuchte Umsätze; {@code null}, wenn keine Umsätze abgerufen wurden
     * @param pendingBookings vorgemerkte Umsätze (noch nicht gebucht, können sich bis zur Buchung ändern);
     *                        {@code null}, wenn keine Umsätze abgerufen wurden
     * @param allowedJobs     für das Konto freigeschaltete Geschäftsvorfälle (Segmentcodes aus den UPD, siehe
     *                        {@link de.bankdesk.bank.BankJobs}); {@code null}, wenn die Bank keine Liste liefert
     * @param accountNumber   Kontonummer laut Bank für Konten ohne IBAN (Kreditkarte: Kartennummer), sonst
     *                        {@code null}
     * @param depot           Wertpapierbestand und -umsätze eines Depots; {@code null} bei anderen Konten oder wenn
     *                        nichts aus dem Depot abgerufen wurde
     */
    public record AccountData(String iban, String bic, String name, String accountType, String currency,
                              String ownerName, BalanceData balance, List<BookingData> bookings,
                              List<BookingData> pendingBookings, Set<String> allowedJobs, String accountNumber,
                              DepotData depot) {

        /** Ohne Depotdaten. */
        public AccountData(String iban, String bic, String name, String accountType, String currency,
                           String ownerName, BalanceData balance, List<BookingData> bookings,
                           List<BookingData> pendingBookings, Set<String> allowedJobs, String accountNumber) {
            this(iban, bic, name, accountType, currency, ownerName, balance, bookings, pendingBookings, allowedJobs,
                    accountNumber, null);
        }

        /** Konto mit IBAN. */
        public AccountData(String iban, String bic, String name, String accountType, String currency,
                           String ownerName, BalanceData balance, List<BookingData> bookings,
                           List<BookingData> pendingBookings, Set<String> allowedJobs) {
            this(iban, bic, name, accountType, currency, ownerName, balance, bookings, pendingBookings, allowedJobs,
                    null);
        }

        /**
         * Schlüssel des Kontos in {@link SyncRequest#sinceFor}: IBAN (ohne Leerraum), sonst Kontonummer.
         */
        public String key() {
            String normalized = iban == null ? "" : iban.replaceAll("\\s", "").toUpperCase(java.util.Locale.ROOT);
            return de.bankdesk.domain.Account.identifier(normalized, accountNumber);
        }

        /** Ohne Angabe der freigeschalteten Geschäftsvorfälle. */
        public AccountData(String iban, String bic, String name, String accountType, String currency,
                           String ownerName, BalanceData balance, List<BookingData> bookings,
                           List<BookingData> pendingBookings) {
            this(iban, bic, name, accountType, currency, ownerName, balance, bookings, pendingBookings, null);
        }

        /** Ohne Vormerkungen. */
        public AccountData(String iban, String bic, String name, String accountType, String currency,
                           String ownerName, BalanceData balance, List<BookingData> bookings) {
            this(iban, bic, name, accountType, currency, ownerName, balance, bookings, null, null);
        }
    }

    public record BalanceData(BigDecimal amount, String currency, LocalDateTime timestamp) {
    }

    /**
     * Daten eines Depots.
     *
     * @param snapshotDate Stichtag des Bestands laut Bank; {@code null}, wenn kein Bestand abgerufen wurde
     * @param positions    Bestand; {@code null}, wenn kein Bestand abgerufen wurde
     * @param transactions Wertpapierumsätze; {@code null}, wenn keine abgerufen wurden
     */
    public record DepotData(LocalDate snapshotDate, List<PositionData> positions,
                            List<DepotTransactionData> transactions) {
    }

    /**
     * Eine Wertpapierposition. {@code quantityNominal}: Bestand ist ein Nominalbetrag (Anleihen), sonst Stück;
     * {@code pricePercent}: Kurs in Prozent vom Nominal.
     */
    public record PositionData(String isin, String wkn, String name, BigDecimal quantity, boolean quantityNominal,
                               BigDecimal price, boolean pricePercent, String priceCurrency, LocalDateTime priceTime,
                               BigDecimal marketValue, String valueCurrency, BigDecimal costPrice) {
    }

    /** Ein Wertpapierumsatz; Zugänge mit positiver, Abgänge mit negativer Stückzahl. */
    public record DepotTransactionData(LocalDate tradeDate, LocalDate valueDate, String isin, String wkn,
                                       String name, BigDecimal quantity, BigDecimal amount, String currency,
                                       String counterparty, String details, String reference, boolean cancelled) {
    }

    /**
     * Ein Umsatz der Bank (gebucht oder vorgemerkt); negative Beträge sind Ausgänge. {@code purpose} ist der
     * Verwendungszweck, wie er in den Fingerprint eingeht (Zeilen mit Leerzeichen verbunden); {@code purposeLines}
     * die Originalzeilen (MT940, sonst {@code null}), aus denen der Import-Filter den Text ohne zerrissene Wörter
     * zusammensetzt. {@code counterpartyEmail}: E-Mail-Adresse der Gegenpartei (PSD2, z. B. PayPal), sonst
     * {@code null}; nicht Teil des Fingerprints.
     */
    public record BookingData(LocalDate bookingDate, LocalDate valueDate, BigDecimal amount, String currency,
                              String counterpartyName, String counterpartyIban, String purpose,
                              String bankReference, List<String> purposeLines, BigDecimal balanceAfter,
                              String counterpartyEmail) {

        /** Ohne E-Mail-Adresse der Gegenpartei. */
        public BookingData(LocalDate bookingDate, LocalDate valueDate, BigDecimal amount, String currency,
                           String counterpartyName, String counterpartyIban, String purpose, String bankReference,
                           List<String> purposeLines, BigDecimal balanceAfter) {
            this(bookingDate, valueDate, amount, currency, counterpartyName, counterpartyIban, purpose, bankReference,
                    purposeLines, balanceAfter, null);
        }

        /** Ohne Saldo nach der Buchung. */
        public BookingData(LocalDate bookingDate, LocalDate valueDate, BigDecimal amount, String currency,
                           String counterpartyName, String counterpartyIban, String purpose, String bankReference,
                           List<String> purposeLines) {
            this(bookingDate, valueDate, amount, currency, counterpartyName, counterpartyIban, purpose, bankReference,
                    purposeLines, null);
        }

        /** Mit Saldo nach der Buchung ({@code null} = nicht geliefert). */
        public BookingData withBalanceAfter(BigDecimal balance) {
            return new BookingData(bookingDate, valueDate, amount, currency, counterpartyName, counterpartyIban,
                    purpose, bankReference, purposeLines, balance, counterpartyEmail);
        }

        /** Ohne Originalzeilen (Mock, CAMT). */
        public BookingData(LocalDate bookingDate, LocalDate valueDate, BigDecimal amount, String currency,
                           String counterpartyName, String counterpartyIban, String purpose, String bankReference) {
            this(bookingDate, valueDate, amount, currency, counterpartyName, counterpartyIban, purpose, bankReference,
                    null);
        }
    }
}
