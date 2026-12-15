package de.bankdesk.bank.psd2;

import java.io.IOException;

/**
 * Der Port der Redirect-URL ist auf 127.0.0.1 oder ::1 von einem anderen Programm belegt (oder gesperrt). Dann darf
 * die Freigabe nicht starten: Der Browser würde die Rückleitung mit dem Code an dieses Programm schicken.
 */
public class PortInUseException extends IOException {

    public PortInUseException(int port, String address, Throwable cause) {
        super("Port " + port + " ist auf " + address + " belegt.", cause);
    }
}
