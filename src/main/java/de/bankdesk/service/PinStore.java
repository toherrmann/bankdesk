package de.bankdesk.service;

import java.util.Optional;

/**
 * Ablage der PIN eines Bank-Zugangs außerhalb der Datenbank (Schlüsselbund des Systems). Schlüssel
 * ist BLZ plus Benutzerkennung, nicht die Zugangs-ID: Nach einem Zurücksetzen der Datenbank würden
 * IDs neu vergeben, und eine fremde PIN kostete einen Fehlversuch bei der Bank.
 *
 * <p>Alle Methoden außer {@link #isAvailable()} können blockieren (z. B. Entsperr-Dialog des
 * Systems) und dürfen nicht im JavaFX-Thread laufen. Keine Methode loggt PIN oder Benutzerkennung.
 */
public interface PinStore {

    /** Ist ein Schlüsselbund nutzbar? Ohne ihn wird die PIN wie früher bei jedem Aufruf abgefragt. */
    boolean isAvailable();

    /** Gespeicherte PIN oder leer (auch, wenn der Schlüsselbund nicht lesbar ist). */
    Optional<char[]> load(String bankCode, String userId);

    /** Speichert die PIN; wirft bei einem Fehler des Schlüsselbunds eine {@link IllegalStateException}. */
    void save(String bankCode, String userId, char[] pin);

    /** Löscht eine gespeicherte PIN; fehlt sie, passiert nichts. */
    void delete(String bankCode, String userId);
}
