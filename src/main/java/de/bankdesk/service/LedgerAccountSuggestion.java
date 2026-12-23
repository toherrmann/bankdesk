package de.bankdesk.service;

/**
 * Treffer der Sachkonto-Suche nach Bezeichnung, für die Vorschlagsliste unter einem Eingabefeld.
 *
 * @param chartName Name des Kontenplans, nur bei der Suche in allen Plänen, sonst {@code null}
 */
public record LedgerAccountSuggestion(String number, String name, String chartName) {
}
