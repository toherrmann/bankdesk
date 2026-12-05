package de.bankdesk.bank;

/**
 * Zugangsdaten für eine Sitzung. Der Record wird nie persistiert oder geloggt (das Speichern der PIN
 * im Schlüsselbund übernimmt {@code service.PinService}). Die PIN ist ein {@code char[]}, damit der
 * Aufrufer sie nach Gebrauch überschreiben kann.
 *
 * @param preferredTanMethod zuletzt verwendetes TAN-Verfahren oder {@code null}
 */
@SuppressWarnings("java:S6218") // kein equals/hashCode für char[] (PIN), wird nie verglichen
public record BankLogin(String bankCode, String userId, char[] pin, String preferredTanMethod) {

    @Override
    public String toString() {
        return "BankLogin[bankCode=" + bankCode + ", userId=" + userId + "]"; // ohne PIN
    }
}
