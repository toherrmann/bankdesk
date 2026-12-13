package de.bankdesk.bank.psd2;

import java.io.Serial;

/**
 * Für einen PSD2-Zugang fehlt eine gültige Freigabe: noch keine Session, abgelaufen oder bei der Bank widerrufen.
 * Die Oberfläche startet dann die Freigabe im Browser und wiederholt den Abruf.
 */
public class ConsentRequiredException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public ConsentRequiredException(String message) {
        super(message);
    }
}
