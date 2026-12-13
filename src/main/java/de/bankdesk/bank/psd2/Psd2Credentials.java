package de.bankdesk.bank.psd2;

import java.util.Arrays;

/**
 * Zugangsdaten für Enable Banking: Application-ID und privater Schlüssel (PEM) aus dem Schlüsselbund. Der Record
 * wird nie gespeichert oder geloggt; der Aufrufer überschreibt den Schlüssel nach Gebrauch mit {@link #wipe()}.
 */
@SuppressWarnings("java:S6218") // kein equals/hashCode für char[] (Schlüssel), wird nie verglichen
public record Psd2Credentials(String applicationId, char[] privateKeyPem) {

    /** Überschreibt den Schlüssel im Speicher. */
    public void wipe() {
        if (privateKeyPem != null) {
            Arrays.fill(privateKeyPem, '\0');
        }
    }

    @Override
    public String toString() {
        return "Psd2Credentials[applicationId=" + applicationId + "]"; // ohne Schlüssel
    }
}
