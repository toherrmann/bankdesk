package de.bankdesk.service;

/**
 * Ergebnis eines an die Bank gesendeten Auftrags (Dauerauftrag anlegen, ändern, löschen; Terminüberweisung löschen).
 *
 * @param transferId Eintrag im Überweisungsprotokoll
 * @param pinWarning Hinweis, wenn sich die PIN nicht speichern ließ, sonst {@code null}
 */
public record OrderOutcome(long transferId, String message, String pinWarning) {
}
