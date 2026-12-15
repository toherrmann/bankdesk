package de.bankdesk.bank.psd2;

import de.bankdesk.bank.SyncRequest;
import de.bankdesk.bank.SyncResult;

import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDateTime;
import java.util.List;

/**
 * Abruf von Konten über PSD2 (Enable Banking). Anders als {@link de.bankdesk.bank.BankConnector} gibt es keine
 * PIN und keine TAN: Der Kontoinhaber gibt den Zugriff einmal im Browser bei seiner Bank frei
 * ({@link #startAuthorization}, {@link #createSession}); die Session gilt dann einige Monate. Nur Abruf, keine
 * Aufträge.
 *
 * <p>Alle Methoden blockieren (Netzwerk) und dürfen nicht im JavaFX-Thread laufen. Die Rückgaben sind reine
 * Datenobjekte, keine JPA-Entitäten.
 */
public interface Psd2Connector {

    /** Banken (ASPSPs) eines Landes, für die Auswahl beim Einrichten. */
    List<Aspsp> aspsps(Psd2Credentials credentials, String country);

    /**
     * Braucht die Freigabe den Browser und eine Rückleitung? Dann startet der Rückleitungs-Server, bevor die
     * Freigabe angelegt wird. Nur die Mock-Bank leitet sofort zurück.
     */
    default boolean needsBrowser() {
        return true;
    }

    /** Startet die Freigabe; die URL wird im Browser geöffnet. */
    Authorization startAuthorization(Psd2Credentials credentials, Aspsp aspsp, String redirectUrl,
                                     Instant validUntil);

    /** Tauscht den Code aus der Rückleitung gegen eine Session. */
    Session createSession(Psd2Credentials credentials, String code);

    /**
     * Ruft Konten der Session und je nach {@code request} Salden und Umsätze ab.
     *
     * @throws ConsentRequiredException die Session ist abgelaufen, widerrufen oder unbekannt
     */
    SyncResult synchronize(Psd2Credentials credentials, String sessionId, SyncRequest request);

    /** Beendet eine Session bei Enable Banking; Fehler werden nur geloggt. */
    void deleteSession(Psd2Credentials credentials, String sessionId);

    /**
     * Eine Bank bei Enable Banking.
     *
     * @param maxConsentValidity längste mögliche Freigabe; {@code null}, wenn die Bank keine angibt
     */
    record Aspsp(String name, String country, Duration maxConsentValidity) {
    }

    /** Gestartete Freigabe. {@code state} schützt die Rückleitung und erscheint nie im Log. */
    record Authorization(URI url, String state) {
        @Override
        public String toString() {
            return "Authorization[url=" + url.getHost() + "]";
        }
    }

    /** Freigegebene Session. Die ID erscheint nie im Log. */
    record Session(String sessionId, LocalDateTime validUntil) {
        @Override
        public String toString() {
            return "Session[validUntil=" + validUntil + "]";
        }
    }
}
