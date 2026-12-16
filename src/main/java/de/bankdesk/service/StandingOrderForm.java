package de.bankdesk.service;

import de.bankdesk.bank.Schedule;

import java.time.LocalDate;

/**
 * Eingaben des Dauerauftragsdialogs (unbereinigt, Betrag als Text in deutscher Schreibweise).
 *
 * @param standingOrderId gespeicherter Dauerauftrag beim Ändern, {@code null} beim Anlegen
 * @param lastDate        letzte Ausführung, {@code null} = unbefristet
 */
public record StandingOrderForm(Long accountId, Long standingOrderId, String recipientName, String recipientIban,
                                String recipientBic, String amountText, String purpose, LocalDate firstDate,
                                Schedule.Unit unit, int interval, int executionDay, LocalDate lastDate) {
}
