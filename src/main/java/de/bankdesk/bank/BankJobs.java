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

    private BankJobs() {
    }
}
