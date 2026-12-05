package de.bankdesk.bank;

import java.io.Serial;

/**
 * Die PIN wurde abgelehnt: von der Bank oder schon lokal, weil sich die mit der PIN verschlüsselten
 * Bankdaten nicht öffnen ließen. Die Meldung enthält nie die PIN.
 */
public class WrongPinException extends RuntimeException {

    @Serial
    private static final long serialVersionUID = 1L;

    public WrongPinException(String message) {
        super(message);
    }
}
