package de.bankdesk.bank.amazon;

import java.net.URI;

/**
 * Browser, in dem der Benutzer bei Amazon angemeldet ist ({@code ui/FxAmazonBrowser} mit einer WebView, in Tests und
 * mit der Mock-Bank {@link de.bankdesk.bank.mock.MockAmazonBrowser}). Wird aus dem Hintergrund-Thread des Abrufs
 * aufgerufen und blockiert, bis die Seite geladen ist.
 *
 * <p>BankDesk liest nur Seiten, nie Eingabefelder; Passwort und 2FA gibt der Benutzer im Fenster selbst ein.
 */
public interface AmazonBrowser {

    /** Lädt die Seite und liefert sie, sobald sie fertig ist. */
    AmazonPage open(URI url);

    /**
     * Zeigt das Fenster mit der aktuellen Seite (Anmeldung, Captcha) und wartet, bis der Benutzer auf einer Seite unter
     * {@code target} angekommen ist; das Fenster wird danach wieder ausgeblendet.
     *
     * @throws de.bankdesk.bank.UserCancelledException Fenster geschlossen oder „Abbrechen“
     */
    AmazonPage requestLogin(URI target);
}
