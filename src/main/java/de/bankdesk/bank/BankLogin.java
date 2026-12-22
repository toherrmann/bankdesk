package de.bankdesk.bank;

/**
 * Zugangsdaten für eine Sitzung. Der Record wird nie persistiert oder geloggt (das Speichern der PIN
 * im Schlüsselbund übernimmt {@code service.PinService}). Die PIN ist ein {@code char[]}, damit der
 * Aufrufer sie nach Gebrauch überschreiben kann.
 *
 * @param preferredTanMethod zuletzt verwendetes TAN-Verfahren oder {@code null}
 * @param accessName         Name des Bank-Zugangs in BankDesk (für die TAN-Dialoge) oder {@code null}
 */
@SuppressWarnings("java:S6218") // kein equals/hashCode für char[] (PIN), wird nie verglichen
public record BankLogin(String bankCode, String userId, char[] pin, String preferredTanMethod, String accessName) {

    /** Ohne Namen des Zugangs (Tests). */
    public BankLogin(String bankCode, String userId, char[] pin, String preferredTanMethod) {
        this(bankCode, userId, pin, preferredTanMethod, null);
    }

    @Override
    public String toString() {
        return "BankLogin[bankCode=" + bankCode + ", userId=" + userId + "]"; // ohne PIN
    }
}
