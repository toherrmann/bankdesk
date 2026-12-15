package de.bankdesk.bank;

/**
 * Segmentcodes der FinTS-Geschäftsvorfälle, wie sie die Bank in den UPD je Konto freischaltet
 * ({@code SyncResult.AccountData.allowedJobs}, gespeichert in {@code Account.allowedJobs}).
 */
public final class BankJobs {

    /** SEPA-Einzelüberweisung. */
    public static final String TRANSFER = "HKCCS";
    /** SEPA-Echtzeitüberweisung (Instant Payment). */
    public static final String INSTANT_TRANSFER = "HKIPZ";
    /** Saldoabfrage. */
    public static final String BALANCE = "HKSAL";
    /** Umsatzabfrage (MT940). */
    public static final String BOOKINGS = "HKKAZ";

    /** Kreditkarte: Saldo (FinTS G112, HKKKS); hbci4j kennt den Geschäftsvorfall nicht, BankDesk rüstet ihn nach. */
    public static final String CARD_BALANCE = "HKKKS";

    /** Kreditkarte: Umsätze (FinTS G112, HKKKU); bei der Deutschen Bank mit TAN. */
    public static final String CARD_BOOKINGS = "HKKKU";

    /** Depot: Wertpapierbestand (MT535, hbci4j {@code WPDepotList}). */
    public static final String DEPOT_LIST = "HKWPD";

    /** Depot: Wertpapierumsätze (MT536, hbci4j {@code WPDepotUms}). */
    public static final String DEPOT_TRANSACTIONS = "HKWDU";

    /**
     * Depot laut UPD: Bestandsabruf erlaubt, Umsatzabruf (HKKAZ) nicht. {@code null} (unbekannt) ist kein Depot.
     */
    public static boolean isDepot(java.util.Collection<String> allowedJobs) {
        return allowedJobs != null && allowedJobs.contains(DEPOT_LIST) && !allowedJobs.contains(BOOKINGS);
    }

    private BankJobs() {
    }
}
