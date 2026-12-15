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

    private BankJobs() {
    }
}
