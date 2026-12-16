package de.bankdesk.service;

import de.bankdesk.bank.Schedule;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Geprüfter Dauerauftrag für die Bestätigungsansicht; IBAN/BIC normalisiert.
 *
 * @param standingOrderId gespeicherter Dauerauftrag beim Ändern, {@code null} beim Anlegen
 * @param orderId         Auftragsnummer der Bank beim Ändern, sonst {@code null}
 */
public record StandingOrderPreview(long accountId, Long standingOrderId, String orderId, String accountName,
                                   String sourceIban, String ownerName, String recipientName, String recipientIban,
                                   String recipientBic, BigDecimal amount, String currency, String purpose,
                                   LocalDate firstDate, Schedule schedule, LocalDate lastDate) {

    public boolean isEdit() {
        return standingOrderId != null;
    }
}
