package de.bankdesk.service;

import java.math.BigDecimal;
import java.util.List;

/** Summenzeile der Umsatzansicht. {@code outgoing} ist negativ. */
public record BookingTotals(int count, BigDecimal incoming, BigDecimal outgoing, BigDecimal sum) {

    public static BookingTotals of(List<BookingRow> rows) {
        BigDecimal incoming = BigDecimal.ZERO;
        BigDecimal outgoing = BigDecimal.ZERO;
        for (BookingRow row : rows) {
            if (row.amount().signum() > 0) {
                incoming = incoming.add(row.amount());
            } else {
                outgoing = outgoing.add(row.amount());
            }
        }
        return new BookingTotals(rows.size(), incoming, outgoing, incoming.add(outgoing));
    }
}
