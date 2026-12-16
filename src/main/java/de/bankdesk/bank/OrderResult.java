package de.bankdesk.bank;

/**
 * Antwort der Bank auf das Anlegen, Ändern oder Löschen eines Auftrags.
 *
 * @param message   Meldung der Bank (für das Protokoll)
 * @param orderId   Auftragsnummer, die die Bank vergeben hat (Anlegen, Ändern), sonst {@code null}
 * @param tanMethod in der Sitzung verwendetes TAN-Verfahren, falls bekannt
 */
public record OrderResult(String message, String orderId, String tanMethod) {
}
