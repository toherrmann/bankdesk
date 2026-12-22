package de.bankdesk.bank;

import de.bankdesk.bank.psd2.AuthorizationWait;

import java.net.URI;
import java.util.List;
import java.util.Optional;

/**
 * Brücke zwischen Bankanbindung und Oberfläche. Während einer Sitzung fragt die Bank blockierend
 * nach TAN-Verfahren, TANs oder Bestätigungen; die UI-Implementierung zeigt dazu Dialoge an und
 * liefert die Antwort zurück. Ein leeres Optional bzw. {@code false} bedeutet: Benutzer hat abgebrochen.
 *
 * <p>Die Methoden werden von einem Arbeits-Thread aufgerufen, nicht vom JavaFX-Thread.
 */
public interface BankInteraction {

    /**
     * Lässt den Benutzer eine Option auswählen (z. B. TAN-Verfahren oder TAN-Medium). {@code context} sagt, für
     * welchen Bank-Zugang (bei allen Rückfragen hier).
     */
    Optional<Choice> choose(TanContext context, String title, String message, List<Choice> options);

    /** Fragt eine TAN ab. {@code challenge} ist der Hinweistext der Bank. */
    Optional<String> askTan(TanContext context, String challenge);

    /**
     * Fragt eine TAN zu einer Grafik ab (photoTAN oder QR-TAN). {@code image} sind die
     * Bilddaten (z. B. PNG), {@code challenge} ist der Hinweistext der Bank.
     */
    Optional<String> askPhotoTan(TanContext context, String challenge, byte[] image);

    /** Legt das Ergebnis der Empfängerprüfung vor. {@code true} = Überweisung trotzdem ausführen. */
    boolean confirmPayee(PayeeCheck check);

    /**
     * Freigabe in der Banking-App (decoupled/pushTAN): zeigt den Hinweis an und kehrt zurück, sobald
     * der Benutzer die Freigabe bestätigt hat. {@code false} = abgebrochen.
     */
    boolean confirmDecoupled(TanContext context, String message);

    /**
     * PSD2-Freigabe: öffnet {@code authorizationUrl} im Browser und zeigt einen Wartehinweis, bis {@code wait}
     * erledigt ist (Rückleitung, Fehler, Zeitlimit). Der Benutzer kann die Adresse nach der Rückleitung auch selbst
     * einfügen ({@link AuthorizationWait#acceptPastedUrl}). {@code false} = abgebrochen.
     *
     * @param automaticReturn läuft der lokale Rückleitungs-Server? Sonst muss die Adresse eingefügt werden.
     */
    default boolean awaitBrowserAuthorization(URI authorizationUrl, AuthorizationWait wait,
                                              boolean automaticReturn) {
        throw new UnsupportedOperationException("Freigabe im Browser wird hier nicht unterstützt.");
    }

    /** Eine Auswahloption: {@code code} geht an die Bank zurück, {@code label} sieht der Benutzer. */
    record Choice(String code, String label) {
        @Override
        public String toString() {
            return label;
        }
    }
}
