package de.bankdesk.service;

import java.util.Optional;

/**
 * Ablage des privaten Schlüssels (PEM) einer Enable-Banking-Application außerhalb der Datenbank (Schlüsselbund des
 * Systems). Schlüssel ist die Application-ID.
 *
 * <p>Alle Methoden außer {@link #isAvailable()} können blockieren (z. B. Entsperr-Dialog des Systems) und dürfen
 * nicht im JavaFX-Thread laufen. Keine Methode loggt den Schlüssel.
 */
public interface Psd2KeyStore {

    /** Ist ein Schlüsselbund nutzbar? Ohne ihn lässt sich kein PSD2-Zugang einrichten. */
    boolean isAvailable();

    /** Gespeicherter Schlüssel oder leer. */
    Optional<char[]> load(String applicationId);

    /** Speichert den Schlüssel; wirft bei einem Fehler des Schlüsselbunds eine {@link IllegalStateException}. */
    void save(String applicationId, char[] privateKeyPem);

    /** Löscht einen gespeicherten Schlüssel; fehlt er, passiert nichts. */
    void delete(String applicationId);
}
