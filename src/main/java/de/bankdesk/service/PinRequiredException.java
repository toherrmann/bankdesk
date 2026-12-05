package de.bankdesk.service;

import java.io.Serial;

/** Für den Bankaufruf ist keine PIN gespeichert; die Oberfläche fragt sie ab und startet neu. */
public class PinRequiredException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public PinRequiredException() {
        super("Bitte die PIN eingeben.");
    }
}
