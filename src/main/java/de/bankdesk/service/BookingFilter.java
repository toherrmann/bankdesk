package de.bankdesk.service;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.Locale;
import java.util.function.Predicate;

/**
 * Filter für die Umsatzansicht. Unveränderlich; {@code null} bzw. leerer Text heißt "egal".
 * Als Record mit einfachen Feldern lässt er sich später speichern (gespeicherte Filter).
 *
 * @param minAmount Betrag von, verglichen mit dem Betrag ohne Vorzeichen
 * @param maxAmount Betrag bis, verglichen mit dem Betrag ohne Vorzeichen
 * @param text      Suchtext in Gegenpartei (Name, E-Mail) und Verwendungszweck (ohne Groß-/Kleinschreibung)
 */
public record BookingFilter(LocalDate from, LocalDate to, BigDecimal minAmount, BigDecimal maxAmount, String text,
                            Direction direction) implements Predicate<BookingRow> {

    public static final BookingFilter NONE = new BookingFilter(null, null, null, null, null, Direction.ALL);

    public enum Direction {
        ALL("Alle"), INCOMING("Eingänge"), OUTGOING("Ausgänge");

        private final String label;

        Direction(String label) {
            this.label = label;
        }

        @Override
        public String toString() {
            return label;
        }
    }

    public BookingFilter {
        direction = direction == null ? Direction.ALL : direction;
        text = text == null || text.isBlank() ? null : text.trim();
    }

    public boolean isEmpty() {
        return equals(NONE);
    }

    @Override
    public boolean test(BookingRow row) {
        if (from != null && row.bookingDate().isBefore(from)) {
            return false;
        }
        if (to != null && row.bookingDate().isAfter(to)) {
            return false;
        }
        BigDecimal absolute = row.amount().abs();
        if (minAmount != null && absolute.compareTo(minAmount) < 0) {
            return false;
        }
        if (maxAmount != null && absolute.compareTo(maxAmount) > 0) {
            return false;
        }
        if (direction == Direction.INCOMING && row.amount().signum() <= 0) {
            return false;
        }
        if (direction == Direction.OUTGOING && row.amount().signum() >= 0) {
            return false;
        }
        return text == null || contains(row.counterparty()) || contains(row.purpose())
                || contains(row.displayPurpose()) || contains(row.counterpartyEmail());
    }

    private boolean contains(String value) {
        return value != null && value.toLowerCase(Locale.GERMANY).contains(text.toLowerCase(Locale.GERMANY));
    }

    public BookingFilter withFrom(LocalDate value) {
        return new BookingFilter(value, to, minAmount, maxAmount, text, direction);
    }

    public BookingFilter withTo(LocalDate value) {
        return new BookingFilter(from, value, minAmount, maxAmount, text, direction);
    }

    public BookingFilter withMinAmount(BigDecimal value) {
        return new BookingFilter(from, to, value, maxAmount, text, direction);
    }

    public BookingFilter withMaxAmount(BigDecimal value) {
        return new BookingFilter(from, to, minAmount, value, text, direction);
    }

    public BookingFilter withText(String value) {
        return new BookingFilter(from, to, minAmount, maxAmount, value, direction);
    }

    public BookingFilter withDirection(Direction value) {
        return new BookingFilter(from, to, minAmount, maxAmount, text, value);
    }
}
