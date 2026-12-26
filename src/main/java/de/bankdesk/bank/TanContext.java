package de.bankdesk.bank;

/**
 * Für welchen Bank-Zugang eine Rückfrage (TAN, App-Freigabe, Auswahl des Verfahrens) kommt. Die Dialoge zeigen
 * das an, damit der Benutzer weiß, mit welcher App er scannen bzw. freigeben muss. Enthält weder PIN noch
 * Benutzerkennung.
 *
 * @param accessName Name des Bank-Zugangs in BankDesk oder {@code null}
 * @param bankCode   BLZ oder {@code null}
 * @param tanMethod  Name des TAN-Verfahrens (z. B. „photoTAN“) oder {@code null}, solange keins gewählt ist
 * @param step       wofür die TAN gerade gilt, wenn das nicht offensichtlich ist (Einrichtung eines neuen Zugangs),
 *                   sonst {@code null}
 */
public record TanContext(String accessName, String bankCode, String tanMethod, String step) {

    public TanContext(String accessName, String bankCode, String tanMethod) {
        this(accessName, bankCode, tanMethod, null);
    }

    /** Ohne Angaben, z. B. in Tests. */
    public static final TanContext NONE = new TanContext(null, null, null);

    /** Zugang aus den Anmeldedaten, noch ohne TAN-Verfahren. */
    public static TanContext of(BankLogin login) {
        return new TanContext(login.accessName(), login.bankCode(), null);
    }

    public TanContext withTanMethod(String name) {
        return new TanContext(accessName, bankCode, name, step);
    }

    public TanContext withStep(String text) {
        return new TanContext(accessName, bankCode, tanMethod, text);
    }
}
