package de.bankdesk.bank.amazon;

import java.math.BigDecimal;
import java.time.DateTimeException;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Liest Zahlungen und Bestellungen aus dem sichtbaren Text der Amazon-Seiten ({@code innerText}), zeilenweise mit
 * Mustern statt CSS-Klassen. GEPRÜFT (Aufbau laut Strukturprobe, amazon.de, 25.12.2026):
 *
 * <pre>
 * Zahlungen:   24. Dezember 2026·AMZN Mktp DE      Bestellungen:  BESTELLUNG AUFGEGEBEN
 *              Bankkonto•••1234                                   24. Dezember 2026
 *              Bestellnummer 302-1234567-1234567                  SUMME
 *              -€23.45                                            23,45 €
 *              Berechnet                                          BESTELLNR. 302-1234567-1234567
 *                                                                 Bestelldetails anzeigen   Rechnung
 *                                                                 Zugestellt: 27. Dezember
 *                                                                 „ “ bzw. „ 2“ (Bild, ggf. Menge)
 *                                                                 Titel des Artikels
 * </pre>
 *
 * Die Fußzeile von „Meine Bestellungen“ beginnt mit „←Zurück“, „Weiter→“ führt zur nächsten Seite.
 */
public final class AmazonTextParser {

    private static final Map<String, Integer> MONTHS = Map.ofEntries(
            Map.entry("januar", 1), Map.entry("jänner", 1), Map.entry("februar", 2), Map.entry("märz", 3),
            Map.entry("maerz", 3), Map.entry("april", 4), Map.entry("mai", 5), Map.entry("juni", 6),
            Map.entry("juli", 7), Map.entry("august", 8), Map.entry("september", 9), Map.entry("oktober", 10),
            Map.entry("november", 11), Map.entry("dezember", 12));

    private static final String DATE = "(\\d{1,2})\\.\\s*(\\p{L}+)\\s+(\\d{4})";
    /** „24. Dezember 2026·AMZN Mktp DE“ (Trenner Mittelpunkt, ggf. mit Leerzeichen). */
    private static final Pattern TRANSACTION_HEAD = Pattern.compile("^" + DATE + "\\s*[·•]\\s*(.*)$");
    private static final Pattern DATE_ONLY = Pattern.compile("^" + DATE + "$");
    static final Pattern ORDER_ID = Pattern.compile("\\b([0-9A-Z]{3}-\\d{7}-\\d{7})\\b");
    /** „-€23.45“, „+€1,234.56“, „-23,45 €“. */
    private static final Pattern AMOUNT = Pattern.compile(
            "^([+\\-−])?\\s*(?:€\\s*([\\d.,]+)|([\\d.,]+)\\s*€)$");
    /** „Weiter→“, „Weiter →“ oder „Weiter -&gt;“ unter „Meine Bestellungen“. */
    private static final Pattern NEXT = Pattern.compile("^Weiter\\s*(→|->)$");
    private static final Pattern ORDER_COUNT = Pattern.compile("^(\\d+)\\s+Bestellung(?:en)?\\s+aufgegeben\\b.*");
    private static final Pattern MARKER = Pattern.compile("^\\s+(\\d*)\\s*$");

    private AmazonTextParser() {
    }

    /** Zahlungen einer Seite, neueste zuerst wie auf der Seite; {@code unreadable} zählt verworfene Einträge. */
    public record Transactions(List<AmazonTransaction> transactions, int unreadable) {
    }

    /**
     * Bestellungen einer Seite; {@code hasNext}: „Weiter→“ vorhanden; {@code count}: Zahl der Bestellungen im Zeitraum
     * laut „98 Bestellungen aufgegeben in“, {@code null} ohne Angabe.
     */
    public record Orders(List<AmazonOrderData> orders, boolean hasNext, Integer count) {
    }

    public static Transactions transactions(String text) {
        List<AmazonTransaction> result = new ArrayList<>();
        int unreadable = 0;
        List<String> lines = lines(text);
        for (int i = 0; i < lines.size(); i++) {
            Matcher head = TRANSACTION_HEAD.matcher(lines.get(i).strip());
            if (!head.matches()) {
                continue;
            }
            LocalDate date = date(head);
            String merchant = head.group(4).strip();
            String payment = null;
            Set<String> orderIds = new LinkedHashSet<>();
            BigDecimal amount = null;
            String status = null;
            int j = i + 1;
            for (; j < lines.size(); j++) {
                String line = lines.get(j).strip();
                if (TRANSACTION_HEAD.matcher(line).matches()) {
                    break;
                }
                if (line.isEmpty()) {
                    continue;
                }
                if (amount != null) {
                    status = line;
                    j++;
                    break;
                }
                BigDecimal parsed = amount(line);
                if (parsed != null) {
                    amount = parsed;
                } else if (line.contains("•••") || line.contains("***")) {
                    payment = line.replaceAll("\\s*(•••|\\*\\*\\*)\\s*", " •••").strip();
                } else if (line.startsWith("Bestellnummer")) {
                    Matcher id = ORDER_ID.matcher(line);
                    while (id.find()) {
                        orderIds.add(id.group(1));
                    }
                }
            }
            if (date == null || amount == null) {
                unreadable++;
            } else {
                result.add(new AmazonTransaction(date, merchant, payment, List.copyOf(orderIds), amount, "EUR",
                        status));
            }
            i = j - 1;
        }
        return new Transactions(result, unreadable);
    }

    public static Orders orders(String text) {
        List<AmazonOrderData> result = new ArrayList<>();
        List<String> lines = lines(text);
        boolean hasNext = lines.stream().anyMatch(line -> NEXT.matcher(line.strip()).matches());
        int i = 0;
        while (i < lines.size()) {
            if (!lines.get(i).strip().equalsIgnoreCase("BESTELLUNG AUFGEGEBEN")) {
                i++;
                continue;
            }
            int end = i + 1;
            while (end < lines.size() && !lines.get(end).strip().equalsIgnoreCase("BESTELLUNG AUFGEGEBEN")
                    && !footer(lines.get(end))) {
                end++;
            }
            AmazonOrderData order = order(lines.subList(i + 1, end));
            if (order != null) {
                result.add(order);
            }
            i = end;
            if (i < lines.size() && footer(lines.get(i))) {
                break;
            }
        }
        Integer count = lines.stream().map(line -> ORDER_COUNT.matcher(line.strip())).filter(Matcher::matches)
                .findFirst().map(matcher -> Integer.parseInt(matcher.group(1))).orElse(null);
        return new Orders(result, hasNext, count);
    }

    /** Beginn der Fußzeile: „←Zurück“, „← Zurück“ oder „&lt;- Zurück“. */
    private static boolean footer(String line) {
        String stripped = line.strip();
        return stripped.startsWith("←") || stripped.matches("^<-\\s*Zurück$");
    }

    private static AmazonOrderData order(List<String> block) {
        LocalDate date = null;
        BigDecimal total = null;
        String orderId = null;
        String status = null;
        List<AmazonOrderData.Item> items = new ArrayList<>();
        boolean details = false;
        for (int i = 0; i < block.size(); i++) {
            String raw = block.get(i);
            String line = raw.strip();
            if (!details) {
                Matcher dateMatch = DATE_ONLY.matcher(line);
                if (date == null && dateMatch.matches()) {
                    date = date(dateMatch);
                } else if (line.equalsIgnoreCase("SUMME") && i + 1 < block.size()) {
                    total = amount(block.get(i + 1).strip());
                } else if (line.toUpperCase(Locale.ROOT).startsWith("BESTELLNR")) {
                    Matcher id = ORDER_ID.matcher(line);
                    orderId = id.find() ? id.group(1) : null;
                } else if (line.startsWith("Bestelldetails anzeigen")) {
                    details = true;
                }
                continue;
            }
            Matcher marker = MARKER.matcher(raw);
            if (!raw.isEmpty() && marker.matches()) {
                // Bildplatz eines Artikels (ggf. mit Menge); der Titel steht in der nächsten nicht leeren Zeile.
                int next = i + 1;
                while (next < block.size() && block.get(next).isBlank()) {
                    next++;
                }
                if (next < block.size()) {
                    int quantity = marker.group(1).isEmpty() ? 1 : Integer.parseInt(marker.group(1));
                    items.add(new AmazonOrderData.Item(Mojibake.repair(block.get(next).strip()), quantity));
                    i = next;
                }
            } else if (status == null && items.isEmpty() && !line.isEmpty()) {
                status = line;
            }
        }
        if (orderId == null) {
            return null;
        }
        return new AmazonOrderData(orderId, date, total, "EUR", status, items);
    }

    /** Betrag in deutscher („1.234,56 €“) oder englischer Schreibweise („-€1,234.56“); sonst {@code null}. */
    static BigDecimal amount(String line) {
        Matcher m = AMOUNT.matcher(line.replace(' ', ' ').strip());
        if (!m.matches()) {
            return null;
        }
        String digits = m.group(2) != null ? m.group(2) : m.group(3);
        BigDecimal value;
        try {
            value = new BigDecimal(normalize(digits));
        } catch (NumberFormatException e) {
            return null;
        }
        String sign = m.group(1);
        return sign != null && !sign.equals("+") ? value.negate() : value;
    }

    /** Das letzte Trennzeichen vor genau zwei Ziffern ist das Dezimalzeichen, die übrigen gruppieren Tausender. */
    private static String normalize(String digits) {
        int decimal = Math.max(digits.lastIndexOf('.'), digits.lastIndexOf(','));
        if (decimal >= 0 && digits.length() - decimal - 1 == 2) {
            return digits.substring(0, decimal).replaceAll("[.,]", "") + "." + digits.substring(decimal + 1);
        }
        return digits.replaceAll("[.,]", "");
    }

    private static LocalDate date(Matcher m) {
        Integer month = MONTHS.get(m.group(2).toLowerCase(Locale.GERMAN));
        if (month == null) {
            return null;
        }
        try {
            return LocalDate.of(Integer.parseInt(m.group(3)), month, Integer.parseInt(m.group(1)));
        } catch (DateTimeException e) {
            return null;
        }
    }

    private static List<String> lines(String text) {
        return text == null ? List.of() : List.of(text.split("\\R", -1));
    }
}
