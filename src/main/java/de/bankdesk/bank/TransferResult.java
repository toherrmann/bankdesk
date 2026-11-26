package de.bankdesk.bank;

/**
 * Antwort der Bank auf eine Überweisung.
 *
 * @param message   Meldung der Bank (für das Protokoll)
 * @param tanMethod in der Sitzung verwendetes TAN-Verfahren, falls bekannt
 */
public record TransferResult(String message, String tanMethod) {
}
