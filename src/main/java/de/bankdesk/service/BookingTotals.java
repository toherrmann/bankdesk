package de.bankdesk.service;

import java.math.BigDecimal;
import java.util.List;

/**
 * Summenzeile der Umsatzansicht. {@code count}, {@code incoming} (positiv), {@code outgoing} (negativ) und
 * {@code sum} beziehen sich nur auf gebuchte Umsätze; Vormerkungen zählen getrennt in {@code pendingCount}
 * und {@code pendingSum}.
 */
public record BookingTotals(int count, BigDecimal incoming, BigDecimal outgoing, BigDecimal sum,
                            int pendingCount, BigDecimal pendingSum) {

    public static BookingTotals of(List<BookingRow> rows) {
        int count = 0;
        BigDecimal incoming = BigDecimal.ZERO;
        BigDecimal outgoing = BigDecimal.ZERO;
        int pendingCount = 0;
        BigDecimal pendingSum = BigDecimal.ZERO;
        for (BookingRow row : rows) {
            if (row.pending()) {
                pendingCount++;
                pendingSum = pendingSum.add(row.amount());
            } else {
                count++;
                if (row.amount().signum() > 0) {
                    incoming = incoming.add(row.amount());
                } else {
                    outgoing = outgoing.add(row.amount());
                }
            }
        }
        return new BookingTotals(count, incoming, outgoing, incoming.add(outgoing), pendingCount, pendingSum);
    }
}
