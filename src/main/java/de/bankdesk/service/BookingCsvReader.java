package de.bankdesk.service;

import de.bankdesk.domain.Ibans;
import de.bankdesk.service.BookingCsvFormat.DateStyle;
import org.apache.commons.csv.CSVFormat;
import org.apache.commons.csv.CSVParser;
import org.apache.commons.csv.CSVRecord;

import java.io.IOException;
import java.io.StringReader;
import java.io.UncheckedIOException;
import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * Liest Umsätze aus CSV-Dateien (Apache Commons CSV): das BankDesk-Standardformat
 * ({@code Buchungstag;Valuta;Betrag;Währung;Empfänger/Auftraggeber;IBAN;Verwendungszweck;Kategorie;Sachkonto})
 * und über eine Spaltenzuordnung die Exporte beliebiger Banken. {@link #detect} erkennt Trennzeichen,
 * Kopfzeile (auch nach Vorspann-Zeilen), Datumsformat, Dezimaltrennzeichen und Zuordnung;
 * {@link #parse} liest die Umsätze und sammelt Fehler mit Zeilennummer. Speichert nichts.
 */
public final class BookingCsvReader {

    /** Kopfzeile wird in so vielen Zeilen am Anfang gesucht. */
    private static final int HEADER_SEARCH_ROWS = 30;
    /** Datum und Dezimaltrennzeichen werden an so vielen Datenzeilen erkannt. */
    private static final int SAMPLE_ROWS = 20;
    private static final int MAX_ERRORS = 50;
    private static final Pattern CURRENCY = Pattern.compile("[A-Z]{3}");
    private static final Pattern COMMA_DECIMAL = Pattern.compile(".*,\\d{1,2}\\s*(€|EUR)?$");
    private static final Pattern POINT_DECIMAL = Pattern.compile(".*\\.\\d{1,2}\\s*(€|EUR)?$");
    private static final Pattern AMOUNT = Pattern.compile("-?\\d+(\\.\\d{1,2})?");

    /** Inhalt einer Datei (dekodierter Text) mit ihrem Namen. */
    public record CsvTable(String fileName, String text) {
    }

    /** Eine Zeile der Datei (Zeilennummer ab 1; bei Texten über mehrere Zeilen die letzte). */
    public record Row(int line, List<String> cells) {

        String cell(Integer column) {
            return column == null || column >= cells.size() ? "" : cells.get(column);
        }
    }

    /** Gelesene Umsätze, Fehler und die Spaltennamen der Kopfzeile; mit Fehlern wird nichts importiert. */
    public record ParseResult(List<ImportedBooking> bookings, List<String> errors, List<String> headers) {

        public ParseResult {
            bookings = List.copyOf(bookings);
            errors = List.copyOf(errors);
            headers = List.copyOf(headers);
        }

        public boolean valid() {
            return errors.isEmpty();
        }
    }

    private BookingCsvReader() {
    }

    /** Liest und dekodiert die Datei (siehe {@link CsvText#decode}). */
    public static CsvTable read(Path file) throws IOException {
        return table(file.getFileName().toString(), Files.readAllBytes(file));
    }

    static CsvTable table(String fileName, byte[] content) {
        return new CsvTable(fileName, CsvText.decode(content));
    }

    /**
     * Zeilen der Datei mit dem Trennzeichen; leere Zeilen fehlen.
     *
     * @throws IllegalArgumentException wenn die Datei kein gültiges CSV ist (z. B. offene Anführungszeichen)
     */
    static List<Row> rows(CsvTable table, char delimiter) {
        CSVFormat format = CSVFormat.DEFAULT.builder()
                .setDelimiter(delimiter)
                .setQuote('"')
                .setIgnoreEmptyLines(true)
                .setTrim(true)
                .get();
        List<Row> rows = new ArrayList<>();
        try (CSVParser parser = format.parse(new StringReader(table.text()))) {
            for (CSVRecord record : parser) {
                List<String> cells = record.toList();
                if (cells.stream().allMatch(String::isEmpty)) {
                    continue;
                }
                rows.add(new Row((int) parser.getCurrentLineNumber(), cells));
            }
        } catch (IOException | UncheckedIOException | IllegalStateException e) {
            throw new IllegalArgumentException(e.getMessage(), e);
        }
        return rows;
    }

    /** Erkennt die Einstellungen der Datei; ohne erkennbare Kopfzeile ist es die erste Zeile ohne Zuordnung. */
    public static BookingCsvFormat detect(CsvTable table) {
        char delimiter = CsvText.detectDelimiter(table.text());
        List<Row> rows;
        try {
            rows = rows(table, delimiter);
        } catch (IllegalArgumentException e) {
            return new BookingCsvFormat(delimiter, 1, DateStyle.DAY_MONTH_YEAR, ',', Map.of());
        }
        Row header = null;
        for (Row row : rows.subList(0, Math.min(rows.size(), HEADER_SEARCH_ROWS))) {
            if (matches(row, BookingCsvField.BOOKING_DATE) && (matches(row, BookingCsvField.AMOUNT)
                    || matches(row, BookingCsvField.DEBIT) || matches(row, BookingCsvField.CREDIT))) {
                header = row;
                break;
            }
        }
        if (header == null) {
            int line = rows.isEmpty() ? 1 : rows.getFirst().line();
            return new BookingCsvFormat(delimiter, line, DateStyle.DAY_MONTH_YEAR, ',', Map.of());
        }
        Map<BookingCsvField, Integer> columns = assign(header.cells());
        List<Row> data = dataRows(rows, header.line());
        List<Row> sample = data.subList(0, Math.min(data.size(), SAMPLE_ROWS));
        return new BookingCsvFormat(delimiter, header.line(), detectDateStyle(sample, columns),
                detectDecimal(sample, columns), columns);
    }

    /**
     * Belegt die Zuordnung neu aus den Spaltennamen der Kopfzeile (nach Änderung von Trennzeichen oder
     * Kopfzeile im Dialog); die übrigen Einstellungen bleiben.
     */
    public static BookingCsvFormat withDetectedColumns(CsvTable table, BookingCsvFormat format) {
        return new BookingCsvFormat(format.delimiter(), format.headerLine(), format.dateStyle(),
                format.decimalSeparator(), assign(headers(table, format)));
    }

    /** Spaltennamen der Kopfzeile (für die Zuordnung im Dialog); leer, wenn die Datei nicht lesbar ist. */
    public static List<String> headers(CsvTable table, BookingCsvFormat format) {
        try {
            Row header = header(rows(table, format.delimiter()), format.headerLine());
            return header == null ? List.of() : header.cells();
        } catch (IllegalArgumentException e) {
            return List.of();
        }
    }

    /**
     * Liest die Umsätze.
     *
     * @param accountIban     IBAN des Zielkontos; weicht die Spalte „IBAN des eigenen Kontos“ ab, ist das ein Fehler
     * @param defaultCurrency Währung ohne Angabe in der Datei (Währung des Kontos)
     */
    public static ParseResult parse(CsvTable table, BookingCsvFormat format, String accountIban,
                                    String defaultCurrency) {
        List<Row> rows;
        try {
            rows = rows(table, format.delimiter());
        } catch (IllegalArgumentException e) {
            return new ParseResult(List.of(), List.of("Die Datei ist keine gültige CSV-Datei: " + e.getMessage()),
                    List.of());
        }
        Row header = header(rows, format.headerLine());
        if (header == null) {
            return new ParseResult(List.of(), List.of("Die Datei enthält keine Umsätze."), List.of());
        }
        Map<BookingCsvField, Integer> columns = format.columns();
        List<String> errors = new ArrayList<>();
        if (!columns.containsKey(BookingCsvField.BOOKING_DATE)) {
            errors.add("Bitte eine Spalte für „Buchungstag“ zuordnen.");
        }
        if (!columns.containsKey(BookingCsvField.AMOUNT) && !columns.containsKey(BookingCsvField.DEBIT)
                && !columns.containsKey(BookingCsvField.CREDIT)) {
            errors.add("Bitte eine Spalte für „Betrag“ (oder „Soll“ und „Haben“) zuordnen.");
        }
        if (!errors.isEmpty()) {
            return new ParseResult(List.of(), errors, header.cells());
        }

        String currency = defaultCurrency == null || defaultCurrency.isBlank() ? "EUR" : defaultCurrency;
        String ownIban = Ibans.normalize(accountIban);
        boolean ibanChecked = false;
        int skippedErrors = 0;
        List<ImportedBooking> bookings = new ArrayList<>();
        for (Row row : dataRows(rows, header.line())) {
            List<String> rowErrors = new ArrayList<>();
            String dateText = cell(row, columns, BookingCsvField.BOOKING_DATE);
            boolean noAmount = cell(row, columns, BookingCsvField.AMOUNT).isEmpty()
                    && cell(row, columns, BookingCsvField.DEBIT).isEmpty()
                    && cell(row, columns, BookingCsvField.CREDIT).isEmpty();
            if (dateText.isEmpty() && noAmount) {
                continue; // Leer-, Zwischen- oder Fußzeile
            }
            LocalDate bookingDate = parseDate(dateText, format.dateStyle());
            if (bookingDate == null && (!dateText.matches(".*\\d.*") || row.cells().size() < header.cells().size())) {
                // Keine Umsatzzeile: Text ohne Ziffern statt Datum (z. B. "Kontostand", "Summe" am Ende eines
                // Exports) oder eine kürzere Zeile ohne Datum. Ein falsches Datum mit Ziffern ist ein Fehler.
                continue;
            }
            String prefix = "Zeile " + row.line() + ": ";
            if (bookingDate == null) {
                rowErrors.add(prefix + (dateText.isEmpty() ? "Der Buchungstag fehlt."
                        : "Der Buchungstag „" + dateText + "“ ist kein Datum (" + format.dateStyle().label() + ")."));
            }
            String valueText = cell(row, columns, BookingCsvField.VALUE_DATE);
            LocalDate valueDate = parseDate(valueText, format.dateStyle());
            if (valueDate == null && !valueText.isEmpty()) {
                rowErrors.add(prefix + "Die Valuta „" + valueText + "“ ist kein Datum ("
                        + format.dateStyle().label() + ").");
            }
            BigDecimal amount = amount(row, columns, format.decimalSeparator(), prefix, rowErrors);
            // Saldo nach der Buchung, optional
            String balanceText = cell(row, columns, BookingCsvField.BALANCE);
            BigDecimal balance = balanceText.isEmpty() ? null
                    : amountOf(balanceText, format.decimalSeparator(), "Der Saldo", prefix, rowErrors);

            String rowCurrency = cell(row, columns, BookingCsvField.CURRENCY).toUpperCase(Locale.ROOT);
            if (rowCurrency.isEmpty()) {
                rowCurrency = currency;
            } else if (!CURRENCY.matcher(rowCurrency).matches()) {
                rowErrors.add(prefix + "Die Währung „" + rowCurrency + "“ ist ungültig.");
            }
            String counterpartyIban = counterpartyIban(cell(row, columns, BookingCsvField.COUNTERPARTY_IBAN),
                    prefix, rowErrors);
            String ledger = cell(row, columns, BookingCsvField.LEDGER_ACCOUNT);
            try {
                ledger = LedgerAccountService.normalizeNumber(ledger);
            } catch (ValidationException e) {
                rowErrors.add(prefix + "Das Sachkonto „" + ledger + "“ darf nur aus Ziffern bestehen (höchstens 10).");
            }
            checkLength(row, columns, BookingCsvField.COUNTERPARTY, 255, prefix, rowErrors);
            checkLength(row, columns, BookingCsvField.PURPOSE, 2000, prefix, rowErrors);
            checkLength(row, columns, BookingCsvField.CATEGORY, 255, prefix, rowErrors);
            String fileIban = Ibans.normalize(cell(row, columns, BookingCsvField.ACCOUNT_IBAN));
            if (!ibanChecked && !fileIban.isEmpty() && !ownIban.isEmpty() && !fileIban.equals(ownIban)) {
                ibanChecked = true;
                rowErrors.add(prefix + "Die Datei gehört zum Konto " + Ibans.format(fileIban) + ", nicht zu "
                        + Ibans.format(ownIban) + ".");
            }

            if (rowErrors.isEmpty()) {
                bookings.add(new ImportedBooking(row.line(), bookingDate, valueDate, amount, rowCurrency,
                        blankToNull(cell(row, columns, BookingCsvField.COUNTERPARTY)), counterpartyIban,
                        blankToNull(cell(row, columns, BookingCsvField.PURPOSE)),
                        blankToNull(cell(row, columns, BookingCsvField.CATEGORY)), ledger, balance));
            } else {
                for (String error : rowErrors) {
                    if (errors.size() < MAX_ERRORS) {
                        errors.add(error);
                    } else {
                        skippedErrors++;
                    }
                }
            }
        }
        if (skippedErrors > 0) {
            errors.add("… und " + skippedErrors + " weitere Fehler.");
        }
        if (bookings.isEmpty() && errors.isEmpty()) {
            errors.add("Die Datei enthält keine Umsätze.");
        }
        return new ParseResult(errors.isEmpty() ? bookings : List.of(), errors, header.cells());
    }

    /**
     * Betrag mit Komma oder Punkt als Dezimaltrennzeichen, mit „+“/„-“, Tausendertrennzeichen und
     * angehängtem „€“ oder „EUR“; höchstens zwei Nachkommastellen.
     *
     * @throws IllegalArgumentException bei ungültigem Betrag
     */
    static BigDecimal parseAmount(String text, char decimalSeparator) {
        String value = text.replace("€", "").replace("EUR", "").replaceAll("[\\s ]", "");
        if (value.startsWith("+")) {
            value = value.substring(1);
        }
        value = decimalSeparator == ','
                ? value.replace(".", "").replace(',', '.')
                : value.replace(",", "");
        if (!AMOUNT.matcher(value).matches()) {
            throw new IllegalArgumentException(text);
        }
        return new BigDecimal(value).setScale(2);
    }

    // ---- Hilfsmethoden --------------------------------------------------------------------

    private static boolean matches(Row row, BookingCsvField field) {
        return row.cells().stream().anyMatch(cell -> field.rank(cell) >= 0);
    }

    /** Je Feld die Spalte mit dem bestpassenden Namen; jede Spalte gehört zu höchstens einem Feld. */
    static Map<BookingCsvField, Integer> assign(List<String> headers) {
        Map<BookingCsvField, Integer> columns = new EnumMap<>(BookingCsvField.class);
        Set<Integer> used = new HashSet<>();
        for (BookingCsvField field : BookingCsvField.values()) {
            int best = -1;
            int bestRank = Integer.MAX_VALUE;
            for (int i = 0; i < headers.size(); i++) {
                int rank = field.rank(headers.get(i));
                if (rank >= 0 && rank < bestRank && !used.contains(i)) {
                    best = i;
                    bestRank = rank;
                }
            }
            if (best >= 0) {
                columns.put(field, best);
                used.add(best);
            }
        }
        return columns;
    }

    private static Row header(List<Row> rows, int headerLine) {
        return rows.stream().filter(row -> row.line() >= headerLine).findFirst().orElse(null);
    }

    private static List<Row> dataRows(List<Row> rows, int headerLine) {
        return rows.stream().filter(row -> row.line() > headerLine).toList();
    }

    private static String cell(Row row, Map<BookingCsvField, Integer> columns, BookingCsvField field) {
        return row.cell(columns.get(field));
    }

    private static DateStyle detectDateStyle(List<Row> sample, Map<BookingCsvField, Integer> columns) {
        List<String> dates = sample.stream().map(row -> cell(row, columns, BookingCsvField.BOOKING_DATE))
                .filter(text -> !text.isEmpty()).toList();
        // Das Format, das die meisten Werte liest (Fuß- oder Zwischenzeilen passen zu keinem)
        DateStyle best = DateStyle.DAY_MONTH_YEAR;
        long bestCount = 0;
        for (DateStyle style : DateStyle.values()) {
            long count = dates.stream().filter(text -> parseDate(text, style) != null).count();
            if (count > bestCount) {
                best = style;
                bestCount = count;
            }
        }
        return best;
    }

    private static char detectDecimal(List<Row> sample, Map<BookingCsvField, Integer> columns) {
        List<String> amounts = new ArrayList<>();
        for (Row row : sample) {
            for (BookingCsvField field : List.of(BookingCsvField.AMOUNT, BookingCsvField.DEBIT, BookingCsvField.CREDIT)) {
                String text = cell(row, columns, field);
                if (!text.isEmpty()) {
                    amounts.add(text);
                }
            }
        }
        if (amounts.stream().anyMatch(text -> COMMA_DECIMAL.matcher(text).matches())) {
            return ',';
        }
        return amounts.stream().anyMatch(text -> POINT_DECIMAL.matcher(text).matches()) ? '.' : ',';
    }

    private static LocalDate parseDate(String text, DateStyle style) {
        return text.isEmpty() ? null : style.parse(text);
    }

    /** Betrag aus „Betrag“ oder aus „Haben“ minus „Soll“ (Soll ohne Vorzeichen oder negativ). */
    private static BigDecimal amount(Row row, Map<BookingCsvField, Integer> columns, char decimal, String prefix,
                                     List<String> errors) {
        if (columns.containsKey(BookingCsvField.AMOUNT)) {
            return amountOf(cell(row, columns, BookingCsvField.AMOUNT), decimal, "Der Betrag", prefix, errors);
        }
        String debitText = cell(row, columns, BookingCsvField.DEBIT);
        String creditText = cell(row, columns, BookingCsvField.CREDIT);
        if (debitText.isEmpty() && creditText.isEmpty()) {
            errors.add(prefix + "Der Betrag fehlt (weder Soll noch Haben).");
            return null;
        }
        BigDecimal debit = debitText.isEmpty() ? BigDecimal.ZERO.setScale(2)
                : amountOf(debitText, decimal, "Der Betrag im Soll", prefix, errors);
        BigDecimal credit = creditText.isEmpty() ? BigDecimal.ZERO.setScale(2)
                : amountOf(creditText, decimal, "Der Betrag im Haben", prefix, errors);
        return debit == null || credit == null ? null : credit.abs().subtract(debit.abs());
    }

    private static BigDecimal amountOf(String text, char decimal, String what, String prefix, List<String> errors) {
        if (text.isEmpty()) {
            errors.add(prefix + what + " fehlt.");
            return null;
        }
        try {
            return parseAmount(text, decimal);
        } catch (IllegalArgumentException e) {
            errors.add(prefix + what + " „" + text + "“ ist ungültig.");
            return null;
        }
    }

    /**
     * IBAN der Gegenpartei. Eine ungültige IBAN ist ein Fehler; Werte, die keine IBAN sind (z. B. eine
     * alte Kontonummer aus Ziffern), bleiben leer.
     */
    private static String counterpartyIban(String text, String prefix, List<String> errors) {
        String iban = Ibans.normalize(text);
        if (iban.isEmpty() || !Character.isLetter(iban.charAt(0))) {
            return null;
        }
        if (!Ibans.isValid(iban)) {
            errors.add(prefix + "Die IBAN „" + text + "“ ist ungültig.");
            return null;
        }
        return iban;
    }

    /** Längen wie in der Datenbank (booking_entry). */
    private static void checkLength(Row row, Map<BookingCsvField, Integer> columns, BookingCsvField field, int max,
                                    String prefix, List<String> errors) {
        if (cell(row, columns, field).length() > max) {
            errors.add(prefix + "„" + field.label() + "“ ist länger als " + max + " Zeichen.");
        }
    }

    private static String blankToNull(String text) {
        return text == null || text.isBlank() ? null : text;
    }
}
