package de.bankdesk.bank.amazon;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Eine Bestellung aus „Meine Bestellungen“. Einzelpreise zeigt die Seite nicht, nur die Summe.
 *
 * @param status z. B. „Zugestellt: 3. Dezember“, „Erstattet“; {@code null} ohne Angabe
 */
public record AmazonOrderData(String orderId, LocalDate orderDate, BigDecimal total, String currency, String status,
                              List<Item> items) {

    public AmazonOrderData {
        items = items == null ? List.of() : List.copyOf(items);
    }

    /** Ein Artikel mit Menge (ohne Angabe 1). */
    public record Item(String title, int quantity) {
    }
}
