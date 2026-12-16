package de.bankdesk.service;

import java.util.List;

/**
 * Ergebnis eines Abrufs von Daueraufträgen und Terminüberweisungen.
 *
 * @param standingOrders     Anzahl laut Bank, {@code -1}, wenn die Bank den Abruf nicht erlaubt
 * @param scheduledTransfers Anzahl laut Bank, {@code -1}, wenn die Bank den Abruf nicht erlaubt
 * @param pinWarning         Hinweis, wenn sich die PIN nicht speichern ließ, sonst {@code null}
 */
public record OrdersFetchOutcome(int standingOrders, int scheduledTransfers, List<String> warnings,
                                 String pinWarning) {
}
