package de.bankdesk.bank;

/**
 * Auftrag an die Bank: Dauerauftrag anlegen, ändern oder löschen.
 *
 * @param sourceIban      Auftraggeberkonto
 * @param sourceOwnerName Name des Auftraggebers
 * @param data            Daten des Dauerauftrags; beim Anlegen ohne {@code orderId}, beim Ändern und Löschen mit
 */
public record StandingOrderOrder(String sourceIban, String sourceOwnerName, StandingOrderData data) {
}
