package de.bankdesk.bank;

/**
 * Ergebnis des Kontoauszugsabrufs für ein Konto, wenn mehrere Konten in einer Sitzung abgerufen werden. Genau eins
 * von {@code result} und {@code error} ist gesetzt.
 *
 * @param error Grund, warum dieses Konto nicht abgerufen wurde (die übrigen Konten sind davon unberührt)
 */
public record AccountStatements(String iban, StatementsResult result, String error) {

    public static AccountStatements ok(String iban, StatementsResult result) {
        return new AccountStatements(iban, result, null);
    }

    public static AccountStatements failed(String iban, String error) {
        return new AccountStatements(iban, null, error);
    }

    /** Das Ergebnis; scheiterte das Konto, der Fehler als Exception. */
    public StatementsResult require() {
        if (result == null) {
            throw new IllegalStateException(error);
        }
        return result;
    }
}
