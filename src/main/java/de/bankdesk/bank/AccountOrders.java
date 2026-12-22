package de.bankdesk.bank;

/**
 * Bestand an Daueraufträgen und Terminüberweisungen eines Kontos, wenn mehrere Konten in einer Sitzung abgerufen
 * werden. Genau eins von {@code result} und {@code error} ist gesetzt.
 *
 * @param error Grund, warum dieses Konto nicht abgerufen wurde (die übrigen Konten sind davon unberührt)
 */
public record AccountOrders(String iban, OrdersResult result, String error) {

    public static AccountOrders ok(String iban, OrdersResult result) {
        return new AccountOrders(iban, result, null);
    }

    public static AccountOrders failed(String iban, String error) {
        return new AccountOrders(iban, null, error);
    }

    /** Das Ergebnis; scheiterte das Konto, der Fehler als Exception. */
    public OrdersResult require() {
        if (result == null) {
            throw new IllegalStateException(error);
        }
        return result;
    }
}
