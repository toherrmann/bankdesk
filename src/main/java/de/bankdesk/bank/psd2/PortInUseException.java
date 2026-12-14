package de.bankdesk.bank.psd2;

import java.io.IOException;

/**
 * Der Port der Redirect-URL ist auf 127.0.0.1 oder ::1 von einem anderen Programm belegt. Dann darf die Freigabe
 * nicht starten: Der Browser würde die Rückleitung mit dem Code an dieses Programm schicken.
 */
public class PortInUseException extends IOException {

    private final int port;

    public PortInUseException(int port, String address, Throwable cause) {
        super("Port " + port + " ist auf " + address + " belegt.", cause);
        this.port = port;
    }

    public int port() {
        return port;
    }
}
