package de.bankdesk.bank;

/**
 * Für welchen Bank-Zugang eine Rückfrage (TAN, App-Freigabe, Auswahl des Verfahrens) kommt. Die Dialoge zeigen
 * das an, damit der Benutzer weiß, mit welcher App er scannen bzw. freigeben muss. Enthält weder PIN noch
 * Benutzerkennung.
 *
 * @param accessName Name des Bank-Zugangs in BankDesk oder {@code null}
 * @param bankCode   BLZ oder {@code null}
 * @param tanMethod  Name des TAN-Verfahrens (z. B. „photoTAN“) oder {@code null}, solange keins gewählt ist
 */
public record TanContext(String accessName, String bankCode, String tanMethod) {

    /** Ohne Angaben, z. B. in Tests. */
    public static final TanContext NONE = new TanContext(null, null, null);

    /** Zugang aus den Anmeldedaten, noch ohne TAN-Verfahren. */
    public static TanContext of(BankLogin login) {
        return new TanContext(login.accessName(), login.bankCode(), null);
    }

    public TanContext withTanMethod(String name) {
        return new TanContext(accessName, bankCode, name);
    }
}
