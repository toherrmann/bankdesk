package de.bankdesk.bank;

import java.math.BigDecimal;
import java.time.LocalDate;

/**
 * Ein Dauerauftrag, wie ihn die Bank liefert (oder wie er an sie geht).
 *
 * @param orderId   Auftragsnummer der Bank, zum Ändern und Löschen nötig
 * @param lastDate  letzte Ausführung oder {@code null} (unbefristet)
 * @param nextDate  nächste Ausführung laut Bank oder {@code null}
 */
public record StandingOrderData(String orderId, String recipientName, String recipientIban, String recipientBic,
                                BigDecimal amount, String currency, String purpose, LocalDate firstDate,
                                Schedule schedule, LocalDate lastDate, LocalDate nextDate, boolean canChange,
                                boolean canDelete) {
}
