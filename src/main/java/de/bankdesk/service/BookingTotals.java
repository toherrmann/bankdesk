package de.bankdesk.service;

import de.bankdesk.domain.Amounts;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Summenzeile der Umsatzansicht, je Währung getrennt (Beträge verschiedener Währungen werden nie zusammengerechnet,
 * z. B. bei PayPal mit Umsätzen in EUR und USD). {@code count}, {@code incoming} (positiv), {@code outgoing}
 * (negativ) und {@code sum} beziehen sich nur auf gebuchte Umsätze; Vormerkungen zählen getrennt in
 * {@code pendingCount} und {@code pendingSum}. Umsätze ohne Währung zählen in der Währung des Kontos.
 */
public record BookingTotals(int count, Map<String, BigDecimal> incoming, Map<String, BigDecimal> outgoing,
                            Map<String, BigDecimal> sum, int pendingCount, Map<String, BigDecimal> pendingSum,
                            String accountCurrency) {

    private static final String EUR = "EUR";

    public static BookingTotals of(List<BookingRow> rows) {
        return of(rows, EUR);
    }

    /** {@code accountCurrency}: Währung des Kontos für Umsätze ohne Währung und für leere Summen (Vorgabe EUR). */
    public static BookingTotals of(List<BookingRow> rows, String accountCurrency) {
        String fallback = accountCurrency == null || accountCurrency.isBlank() ? EUR : accountCurrency;
        int count = 0;
        Map<String, BigDecimal> incoming = new TreeMap<>();
        Map<String, BigDecimal> outgoing = new TreeMap<>();
        Map<String, BigDecimal> sum = new TreeMap<>();
        int pendingCount = 0;
        Map<String, BigDecimal> pendingSum = new TreeMap<>();
        for (BookingRow row : rows) {
            String currency = row.currency() == null || row.currency().isBlank() ? fallback : row.currency();
            if (row.pending()) {
                pendingCount++;
                pendingSum.merge(currency, row.amount(), BigDecimal::add);
            } else {
                count++;
                (row.amount().signum() > 0 ? incoming : outgoing).merge(currency, row.amount(), BigDecimal::add);
                sum.merge(currency, row.amount(), BigDecimal::add);
            }
        }
        return new BookingTotals(count, Collections.unmodifiableMap(incoming), Collections.unmodifiableMap(outgoing),
                Collections.unmodifiableMap(sum), pendingCount, Collections.unmodifiableMap(pendingSum), fallback);
    }

    /** Betrag einer Währung, 0 ohne Umsätze in ihr. */
    public static BigDecimal amount(Map<String, BigDecimal> sums, String currency) {
        return sums.getOrDefault(currency, BigDecimal.ZERO);
    }

    /**
     * Summen für die Anzeige, z. B. {@code 12,50 €} oder {@code 12,50 € + 3,00 $}: Kontowährung zuerst, weitere mit
     * {@code +} angehängt; ohne Umsätze 0 in der Kontowährung.
     */
    public String format(Map<String, BigDecimal> sums) {
        if (sums.isEmpty()) {
            return Amounts.format(BigDecimal.ZERO.setScale(2), accountCurrency);
        }
        List<String> parts = new ArrayList<>();
        if (sums.containsKey(accountCurrency)) {
            parts.add(Amounts.format(sums.get(accountCurrency), accountCurrency));
        }
        sums.forEach((currency, amount) -> {
            if (!currency.equals(accountCurrency)) {
                parts.add(Amounts.format(amount, currency));
            }
        });
        return String.join(" + ", parts);
    }
}
