package de.bankdesk.bank.amazon;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

/**
 * Eine Zahlung aus „Ihre Zahlungen › Transaktionen“.
 *
 * @param merchant      Verkäufer laut Amazon, z. B. „AMZN Mktp DE“ oder „Amazon.de“
 * @param paymentMethod Zahlungsmittel, z. B. „Bankkonto •••1234“
 * @param orderIds      Bestellnummern (meist eine)
 * @param amount        Zahlung negativ, Erstattung positiv
 * @param status        z. B. „Berechnet“, „Erstattet“
 */
public record AmazonTransaction(LocalDate date, String merchant, String paymentMethod, List<String> orderIds,
                                BigDecimal amount, String currency, String status) {

    public AmazonTransaction {
        orderIds = orderIds == null ? List.of() : List.copyOf(orderIds);
    }

    /**
     * Abgeschlossen („Berechnet“, „Erstattet“)? Andere Status (z. B. noch nicht belastet) gelten als Vormerkung.
     * UNGEPRÜFT: welche weiteren Status Amazon zeigt.
     */
    public boolean booked() {
        return "Berechnet".equalsIgnoreCase(status) || "Erstattet".equalsIgnoreCase(status);
    }
}
