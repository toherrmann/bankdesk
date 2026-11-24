package de.bankdesk.fints;

/** Der Benutzer hat eine PIN-, TAN- oder Auswahl-Abfrage abgebrochen. */
public class UserCancelledException extends RuntimeException {

    public UserCancelledException() {
        super("Vom Benutzer abgebrochen.");
    }
}
