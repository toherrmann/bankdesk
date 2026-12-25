package de.bankdesk.bank.amazon;

import java.net.URI;
import java.util.List;
import java.util.Optional;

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

    /**
     * Klickt auf der aktuellen Seite das erste Element (Link, Button) mit einem der Texte und liefert die Seite, sobald
     * sie sich geändert hat (neu geladen oder nachgeladen). Leer, wenn es kein solches Element gibt oder es gesperrt
     * ist (letzte Seite).
     */
    Optional<AmazonPage> click(List<String> labels);

    /**
     * Scrollt ans Ende der Seite, damit sie weitere Einträge nachlädt (endloses Scrollen, z. B. „Ihre Zahlungen“), und
     * liefert die Seite danach: alte und neue Einträge, oder nur ein Ausschnitt, wenn oben Einträge wegfallen (die
     * Zahlungsliste von amazon.de). Leer, wenn nichts mehr nachkommt.
     */
    Optional<AmazonPage> loadMore();

    /**
     * Lädt mehrere Seiten gleichzeitig (eigene Browser im Hintergrund mit derselben Anmeldung, die aktuelle Seite bleibt)
     * und liefert sie in derselben Reihenfolge. Eine Seite, die zur Anmeldung führt, kommt so zurück; der Aufrufer
     * öffnet sie dann mit {@link #open} und {@link #requestLogin}. Ohne eigene Umsetzung nacheinander.
     */
    default List<AmazonPage> openAll(List<URI> urls) {
        return urls.stream().map(this::open).toList();
    }

    /**
     * Werte ({@code value}) der Optionen der Auswahl mit dieser ID auf der aktuellen Seite, z. B. {@code year-2024} aus
     * {@code time-filter} unter „Meine Bestellungen“. Leer, wenn es sie nicht gibt.
     */
    default List<String> selectOptions(String id) {
        return List.of();
    }

    /** Am Ende eines Abrufs: Fenster schließen (die Anmeldung bleibt bis zum Programmende im Speicher). */
    default void finish() {
    }
}
