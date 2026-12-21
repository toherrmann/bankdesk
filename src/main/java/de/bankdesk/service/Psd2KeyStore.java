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

    /**
     * Fehler, wenn {@link #load} für einen eingerichteten Zugang nichts liefert, mit Ursache und Abhilfe. java-keyring
     * liest nur den Standard-Schlüsselbund: Hat sich der geändert (unter GNOME z. B. ein neu angelegter „Default
     * Keyring“), liegt der Eintrag noch im alten, ist für BankDesk aber unsichtbar (beobachtet 21.12.2026). Die
     * Application-ID ist kein Geheimnis und nennt die passende .pem-Datei.
     *
     * @param keyringAvailable Ergebnis von {@link #isAvailable()}
     */
    static IllegalStateException missingKey(String applicationId, boolean keyringAvailable) {
        if (!keyringAvailable) {
            return new IllegalStateException("Der Schlüsselbund des Systems ist nicht erreichbar, deshalb lässt sich "
                    + "der Schlüssel für Enable Banking nicht lesen. Bitte prüfen, ob der Schlüsselbund-Dienst läuft "
                    + "(unter Linux z. B. GNOME Keyring oder KWallet), und BankDesk neu starten.");
        }
        return new IllegalStateException("Der Schlüssel für Enable Banking (Application-ID " + applicationId
                + ") wurde im Standard-Schlüsselbund des Systems nicht gefunden. Er kann in einem anderen oder "
                + "gesperrten Schlüsselbund liegen, z. B. wenn sich der Standard-Schlüsselbund geändert hat.\n\n"
                + "Abhilfe: Im Bereich „Bank-Zugänge“ den Zugang bearbeiten und den privaten Schlüssel erneut laden "
                + "(Datei meist „" + applicationId + ".pem“). Konten, Umsätze und Freigabe bleiben erhalten.");
    }
}
