package de.bankdesk.fints;

import java.util.List;
import java.util.Optional;

/**
 * Brücke zwischen der FinTS-Bibliothek und der Oberfläche. hbci4j fragt während einer
 * Sitzung blockierend nach TAN-Verfahren und TANs; die UI-Implementierung zeigt dazu Dialoge
 * an und liefert die Antwort zurück. Ein leeres Optional bedeutet: Benutzer hat abgebrochen.
 *
 * <p>Die Methoden werden von einem Arbeits-Thread aufgerufen, nicht vom JavaFX-Thread.
 */
public interface TanPrompter {

    /** Lässt den Benutzer eine Option auswählen (z. B. TAN-Verfahren oder TAN-Medium). */
    Optional<Choice> choose(String title, String message, List<Choice> options);

    /** Fragt eine TAN ab. {@code challenge} ist der Hinweistext der Bank. */
    Optional<String> askTan(String challenge);

    /**
     * Fragt eine TAN zu einer Grafik ab (photoTAN oder QR-TAN). {@code image} sind die
     * Bilddaten (z. B. PNG), {@code challenge} ist der Hinweistext der Bank.
     */
    Optional<String> askPhotoTan(String challenge, byte[] image);

    /** Eine Auswahloption: {@code code} geht an die Bank zurück, {@code label} sieht der Benutzer. */
    record Choice(String code, String label) {
        @Override
        public String toString() {
            return label;
        }
    }
}
