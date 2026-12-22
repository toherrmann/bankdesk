package de.bankdesk.service;

import java.util.List;

/**
 * Ergebnis eines Abrufs mehrerer Konten eines Bank-Zugangs in einer Sitzung („Alle abrufen“ bei Kontoauszügen und
 * Daueraufträgen).
 *
 * @param accounts   je Konto Ergebnis oder Fehler; leer, wenn der Zugang kein passendes Konto hat (kein Bankkontakt)
 * @param pinWarning Hinweis, wenn sich die PIN nicht speichern ließ, sonst {@code null}
 * @param <T>        Ergebnis je Konto ({@link StatementsFetchOutcome} bzw. {@link OrdersFetchOutcome})
 */
public record AccessFetchOutcome<T>(List<AccountResult<T>> accounts, String pinWarning) {

    /**
     * Ein Konto: genau eins von {@code outcome} und {@code error} ist gesetzt.
     *
     * @param error Grund, warum dieses Konto nicht abgerufen oder gespeichert wurde
     */
    public record AccountResult<T>(AccountView account, T outcome, String error) {
    }

    /** Anzahl der Konten mit Fehler. */
    public long failures() {
        return accounts.stream().filter(result -> result.error() != null).count();
    }
}
