package de.bankdesk.service;

import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.time.format.ResolverStyle;
import java.util.EnumMap;
import java.util.Map;
import java.util.regex.Pattern;

/**
 * Einstellungen zum Lesen einer Umsatzdatei: Trennzeichen, Zeile der Kopfzeile (ab 1), Datumsformat,
 * Dezimaltrennzeichen und Zuordnung der Felder zu Spalten (ab 0). Wird aus der Datei erkannt
 * ({@link BookingCsvReader#detect}) und kann im Dialog geändert werden.
 */
public record BookingCsvFormat(char delimiter, int headerLine, DateStyle dateStyle, char decimalSeparator,
                               Map<BookingCsvField, Integer> columns) {

    public BookingCsvFormat {
        columns = columns.isEmpty() ? Map.of() : Map.copyOf(new EnumMap<>(columns));
    }

    public BookingCsvFormat withDelimiter(char value) {
        return new BookingCsvFormat(value, headerLine, dateStyle, decimalSeparator, columns);
    }

    public BookingCsvFormat withHeaderLine(int value) {
        return new BookingCsvFormat(delimiter, value, dateStyle, decimalSeparator, columns);
    }

    public BookingCsvFormat withDateStyle(DateStyle value) {
        return new BookingCsvFormat(delimiter, headerLine, value, decimalSeparator, columns);
    }

    public BookingCsvFormat withDecimalSeparator(char value) {
        return new BookingCsvFormat(delimiter, headerLine, dateStyle, value, columns);
    }

    /** Ordnet dem Feld eine Spalte zu; {@code null} entfernt die Zuordnung. */
    public BookingCsvFormat withColumn(BookingCsvField field, Integer column) {
        Map<BookingCsvField, Integer> changed = new EnumMap<>(BookingCsvField.class);
        changed.putAll(columns);
        if (column == null) {
            changed.remove(field);
        } else {
            changed.put(field, column);
        }
        return new BookingCsvFormat(delimiter, headerLine, dateStyle, decimalSeparator, changed);
    }

    /** Datumsformate der Exporte. */
    public enum DateStyle {
        DAY_MONTH_YEAR("TT.MM.JJJJ", "d.M.uuuu", "\\d{1,2}\\.\\d{1,2}\\.\\d{4}"),
        DAY_MONTH_SHORT_YEAR("TT.MM.JJ", "d.M.uu", "\\d{1,2}\\.\\d{1,2}\\.\\d{2}"),
        ISO("JJJJ-MM-TT", "uuuu-M-d", "\\d{4}-\\d{1,2}-\\d{1,2}");

        private final String label;
        private final DateTimeFormatter formatter;
        /** Stellenzahl prüfen: "d.M.uuuu" liest sonst auch "31.08.26" (als Jahr 26). */
        private final Pattern shape;

        DateStyle(String label, String pattern, String shape) {
            this.label = label;
            this.formatter = DateTimeFormatter.ofPattern(pattern).withResolverStyle(ResolverStyle.STRICT);
            this.shape = Pattern.compile(shape);
        }

        /** Datum oder {@code null}, wenn der Text nicht diesem Format entspricht. */
        LocalDate parse(String text) {
            if (text == null || !shape.matcher(text).matches()) {
                return null;
            }
            try {
                return LocalDate.parse(text, formatter);
            } catch (DateTimeParseException e) {
                return null;
            }
        }

        public String label() {
            return label;
        }

        @Override
        public String toString() {
            return label;
        }
    }
}
