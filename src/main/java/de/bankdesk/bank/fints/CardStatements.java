package de.bankdesk.bank.fints;

import de.bankdesk.bank.SyncResult.BalanceData;
import de.bankdesk.bank.SyncResult.BookingData;
import org.kapott.hbci.manager.HBCIUtilsInternal;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalTime;
import java.time.format.DateTimeFormatter;
import java.time.format.DateTimeParseException;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Properties;

/**
 * Liest die Antwort auf HKKKU (Kreditkartenumsätze, FinTS G112) aus {@link CardStatementResult}.
 *
 * <p>Belegung je Umsatz laut lib-fints (LGPL): Kartennummer, Belegdatum, Buchungsdatum, Abrechnungsdatum, Valuta,
 * Originalbetrag (Wert, Währung, Soll/Haben), Kurs, Buchungsbetrag (Wert, Währung, Soll/Haben), acht Textzeilen,
 * Land, Händler, Terminal, abgerechnet (J/N), Buchungsreferenz.
 *
 * <p>GEPRÜFT (Deutsche Bank, 15.12.2026): zwei BusinessCards, je 8 gebuchte Umsätze über 805 Tage, alle „abgerechnet
 * J“, Händler in Feld 21, Referenz in Feld 24; Saldo nur bei einer Karte (bei der anderen leer). Der zweite Abruf ab
 * dem letzten Buchungstag lieferte je einen Umsatz und speicherte keinen doppelt.
 */
public final class CardStatements {

    /** Vormerkung: Die Deutsche Bank liefert sie als Umsatz mit „Vorgemerkt…“ in der ersten Textzeile. */
    // UNGEPRÜFT (Deutsche Bank): laut Fehlerbericht eines anderen Programms (GiroCrab #2113); ob „abgerechnet“
    // (Feld 23) oder ein leeres Buchungsdatum es auch anzeigt, ist offen.
    private static final String PENDING_PREFIX = "vorgemerkt";

    private static final DateTimeFormatter DATE = DateTimeFormatter.BASIC_ISO_DATE;

    private CardStatements() {
    }

    /** Gebuchte und vorgemerkte Umsätze, Saldo und übersprungene Einträge. */
    public record Statement(BalanceData balance, List<BookingData> booked, List<BookingData> pending, int skipped) {
    }

    public static Statement read(List<Properties> segments, String accountCurrency) {
        BalanceData balance = null;
        List<BookingData> booked = new ArrayList<>();
        List<BookingData> pending = new ArrayList<>();
        int skipped = 0;
        for (Properties segment : segments) {
            if (balance == null) {
                balance = balance(segment, accountCurrency);
            }
            for (int i = 0; ; i++) {
                String prefix = HBCIUtilsInternal.withCounter("transactions", i) + ".";
                if (segment.getProperty(prefix + "cardnumber") == null) {
                    break;
                }
                BookingData booking = booking(segment, prefix, accountCurrency);
                if (booking == null) {
                    skipped++;
                } else if (isPending(segment, prefix)) {
                    pending.add(booking);
                } else {
                    booked.add(booking);
                }
            }
        }
        return new Statement(balance, booked, pending, skipped);
    }

    static BalanceData balance(Properties segment, String accountCurrency) {
        BigDecimal amount = amount(segment.getProperty("balance.value"), segment.getProperty("balance.CreditDebit"));
        if (amount == null) {
            return null;
        }
        LocalDate date = date(segment.getProperty("balance.date"));
        LocalTime time = time(segment.getProperty("balance.time"));
        return new BalanceData(amount, blankTo(segment.getProperty("balance.curr"), accountCurrency),
                date == null ? null : date.atTime(time == null ? LocalTime.MIDNIGHT : time));
    }

    private static BookingData booking(Properties segment, String prefix, String accountCurrency) {
        LocalDate bookingDate = date(segment.getProperty(prefix + "bookingdate"));
        LocalDate receiptDate = date(segment.getProperty(prefix + "receiptdate"));
        if (bookingDate == null) {
            bookingDate = receiptDate;
        }
        BigDecimal amount = amount(segment.getProperty(prefix + "value"), segment.getProperty(prefix + "creditdebit"));
        if (bookingDate == null || amount == null) {
            return null;
        }
        LocalDate valueDate = date(segment.getProperty(prefix + "valuedate"));
        List<String> lines = new ArrayList<>();
        for (int n = 1; n <= 8; n++) {
            String line = segment.getProperty(prefix + "text" + n);
            if (line != null && !line.isBlank()) {
                lines.add(line.strip());
            }
        }
        String merchant = blankTo(segment.getProperty(prefix + "merchant"), null);
        String purpose = lines.isEmpty() ? (merchant == null ? "Kreditkartenumsatz" : merchant) : String.join(" ", lines);
        return new BookingData(bookingDate, valueDate == null ? bookingDate : valueDate, amount,
                blankTo(segment.getProperty(prefix + "currency"), accountCurrency), merchant, null, purpose,
                blankTo(segment.getProperty(prefix + "reference"), null), lines.isEmpty() ? null : lines);
    }

    private static boolean isPending(Properties segment, String prefix) {
        for (int n = 1; n <= 8; n++) {
            String line = segment.getProperty(prefix + "text" + n);
            if (line != null && !line.isBlank()) {
                return line.strip().toLowerCase(Locale.ROOT).startsWith(PENDING_PREFIX);
            }
        }
        return false;
    }

    /** Betrag mit Vorzeichen aus Soll/Haben ({@code D} = Ausgang); deutsches Dezimalkomma. */
    static BigDecimal amount(String value, String creditDebit) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        if (normalized.contains(",")) {
            normalized = normalized.replace(".", "").replace(',', '.');
        }
        try {
            BigDecimal amount = new BigDecimal(normalized).abs();
            String sign = creditDebit == null ? "" : creditDebit.strip().toUpperCase(Locale.ROOT);
            return sign.startsWith("D") ? amount.negate() : amount;
        } catch (NumberFormatException e) {
            return null;
        }
    }

    static LocalDate date(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String normalized = value.strip();
        try {
            return normalized.contains("-") ? LocalDate.parse(normalized) : LocalDate.parse(normalized, DATE);
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static LocalTime time(String value) {
        if (value == null || value.isBlank()) {
            return null;
        }
        String digits = value.strip().replace(":", "");
        try {
            return digits.length() == 6 ? LocalTime.parse(digits, DateTimeFormatter.ofPattern("HHmmss")) : null;
        } catch (DateTimeParseException e) {
            return null;
        }
    }

    private static String blankTo(String value, String fallback) {
        return value == null || value.isBlank() ? fallback : value.strip();
    }
}
