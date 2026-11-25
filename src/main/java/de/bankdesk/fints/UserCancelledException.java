package de.bankdesk.fints;

import java.io.Serial;

/** Der Benutzer hat eine PIN-, TAN- oder Auswahl-Abfrage abgebrochen. */
public class UserCancelledException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public UserCancelledException() {
        super("Vom Benutzer abgebrochen.");
    }
}
