package de.bankdesk.service.datev;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.nio.charset.Charset;
import java.nio.charset.CharsetEncoder;
import java.text.Normalizer;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Locale;

/**
 * Schreibt einen DATEV-Buchungsstapel (Format EXTF 700, Kategorie 21, Formatversion 13): Kopfzeile, Spaltenzeile,
 * je Umsatz eine Zeile. Rein und ohne Spring, damit es sich Feld für Feld testen lässt. Formatversion 13 hat 125 Spalten
 * (Version 12 endet nach „EU-Steuersatz (Ursprung)“, 13 ergänzt „Abw. Skontokonto“). Die Belegung leerer Felder
 * (leer, {@code ""} oder {@code 0}) stammt aus dem beim Steuerberater erprobten Export in {@code ing-diba-fibu}; der
 * schrieb Formatversion 13 mit nur 124 Spalten und „Buchungstyp (Anzahlungen)“ statt „Buchungstyp“.
 *
 * @see <a href="https://developer.datev.de/de/file-format/details/datev-format/format-description/header">DATEV-Format</a>
 */
public final class DatevBookingBatchWriter {

    /** DATEV liest die Datei als Windows-1252. */
    public static final Charset CHARSET = Charset.forName("windows-1252");
    static final String SEPARATOR = ";";
    static final int TEXT_MAX = 60;
    static final int TITLE_MAX = 30;

    /** Spaltennamen des Buchungsstapels (zweite Zeile). */
    static final List<String> COLUMNS = List.of(
            "Umsatz (ohne Soll/Haben-Kz)",
            "Soll/Haben-Kennzeichen",
            "WKZ Umsatz",
            "Kurs",
            "Basis-Umsatz",
            "WKZ Basis-Umsatz",
            "Konto",
            "Gegenkonto (ohne BU-Schlüssel)",
            "BU-Schlüssel",
            "Belegdatum",
            "Belegfeld 1",
            "Belegfeld 2",
            "Skonto",
            "Buchungstext",
            "Postensperre",
            "Diverse Adressnummer",
            "Geschäftspartnerbank",
            "Sachverhalt",
            "Zinssperre",
            "Beleglink",
            "Beleginfo - Art 1",
            "Beleginfo - Inhalt 1",
            "Beleginfo - Art 2",
            "Beleginfo - Inhalt 2",
            "Beleginfo - Art 3",
            "Beleginfo - Inhalt 3",
            "Beleginfo - Art 4",
            "Beleginfo - Inhalt 4",
            "Beleginfo - Art 5",
            "Beleginfo - Inhalt 5",
            "Beleginfo - Art 6",
            "Beleginfo - Inhalt 6",
            "Beleginfo - Art 7",
            "Beleginfo - Inhalt 7",
            "Beleginfo - Art 8",
            "Beleginfo - Inhalt 8",
            "KOST1 - Kostenstelle",
            "KOST2 - Kostenstelle",
            "Kost-Menge",
            "EU-Land u. UStID (Bestimmung)",
            "EU-Steuersatz (Bestimmung)",
            "Abw. Versteuerungsart",
            "Sachverhalt L+L",
            "Funktionsergänzung L+L",
            "BU 49 Hauptfunktionstyp",
            "BU 49 Hauptfunktionsnummer",
            "BU 49 Funktionsergänzung",
            "Zusatzinformation - Art 1",
            "Zusatzinformation- Inhalt 1",
            "Zusatzinformation - Art 2",
            "Zusatzinformation- Inhalt 2",
            "Zusatzinformation - Art 3",
            "Zusatzinformation- Inhalt 3",
            "Zusatzinformation - Art 4",
            "Zusatzinformation- Inhalt 4",
            "Zusatzinformation - Art 5",
            "Zusatzinformation- Inhalt 5",
            "Zusatzinformation - Art 6",
            "Zusatzinformation- Inhalt 6",
            "Zusatzinformation - Art 7",
            "Zusatzinformation- Inhalt 7",
            "Zusatzinformation - Art 8",
            "Zusatzinformation- Inhalt 8",
            "Zusatzinformation - Art 9",
            "Zusatzinformation- Inhalt 9",
            "Zusatzinformation - Art 10",
            "Zusatzinformation- Inhalt 10",
            "Zusatzinformation - Art 11",
            "Zusatzinformation- Inhalt 11",
            "Zusatzinformation - Art 12",
            "Zusatzinformation- Inhalt 12",
            "Zusatzinformation - Art 13",
            "Zusatzinformation- Inhalt 13",
            "Zusatzinformation - Art 14",
            "Zusatzinformation- Inhalt 14",
            "Zusatzinformation - Art 15",
            "Zusatzinformation- Inhalt 15",
            "Zusatzinformation - Art 16",
            "Zusatzinformation- Inhalt 16",
            "Zusatzinformation - Art 17",
            "Zusatzinformation- Inhalt 17",
            "Zusatzinformation - Art 18",
            "Zusatzinformation- Inhalt 18",
            "Zusatzinformation - Art 19",
            "Zusatzinformation- Inhalt 19",
            "Zusatzinformation - Art 20",
            "Zusatzinformation- Inhalt 20",
            "Stück",
            "Gewicht",
            "Zahlweise",
            "Forderungsart",
            "Veranlagungsjahr",
            "Zugeordnete Fälligkeit",
            "Skontotyp",
            "Auftragsnummer",
            "Buchungstyp",
            "USt-Schlüssel (Anzahlungen)",
            "EU-Land (Anzahlungen)",
            "Sachverhalt L+L (Anzahlungen)",
            "EU-Steuersatz (Anzahlungen)",
            "Erlöskonto (Anzahlungen)",
            "Herkunft-Kz",
            "Buchungs GUID",
            "KOST-Datum",
            "SEPA-Mandatsreferenz",
            "Skontosperre",
            "Gesellschaftername",
            "Beteiligtennummer",
            "Identifikationsnummer",
            "Zeichnernummer",
            "Postensperre bis",
            "Bezeichnung SoBil-Sachverhalt",
            "Kennzeichen SoBil-Buchung",
            "Festschreibung",
            "Leistungsdatum",
            "Datum Zuord. Steuerperiode",
            "Fälligkeit",
            "Generalumkehr (GU)",
            "Steuersatz",
            "Land",
            "Abrechnungsreferenz",
            "BVV-Position",
            "EU-Land u. UStID (Ursprung)",
            "EU-Steuersatz (Ursprung)",
            "Abw. Skontokonto");

    /** Felder ohne Anführungszeichen leer (sonst {@code ""}), 0-basiert. */
    private static final int[] PLAIN_EMPTY = {3, 4, 12, 14, 16, 17, 18, 38, 40, 42, 43, 44, 45, 46, 87, 88, 89, 91, 92,
            93, 98, 99, 103, 110, 114, 115, 116, 118, 124};
    /** Felder mit 0, 0-basiert. */
    private static final int[] ZERO = {96, 100, 105, 111, 113, 117, 121};

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("yyyyMMdd");
    private static final DateTimeFormatter CREATED = DateTimeFormatter.ofPattern("yyyyMMddHHmmssSSS");
    private static final DateTimeFormatter DOCUMENT_DATE = DateTimeFormatter.ofPattern("ddMM");

    /**
     * Kopfangaben des Stapels.
     *
     * @param consultantNumber Beraternummer
     * @param clientNumber     Mandantennummer
     * @param ledgerLength     Sachkontenlänge (Stellen)
     * @param from             erster Tag des Stapels
     * @param to               letzter Tag des Stapels (im selben Jahr)
     * @param title            Bezeichnung, wird auf 30 Zeichen gekürzt
     * @param chartCode        Sachkontenrahmen ({@code 03}, {@code 04}) oder {@code null}
     */
    public record Header(String consultantNumber, String clientNumber, int ledgerLength, LocalDate from, LocalDate to,
                         String title, String currency, String chartCode) {
    }

    /**
     * Eine Buchung aus Sicht des Bankkontos.
     *
     * @param amount        Betrag mit Vorzeichen (negativ = Ausgang)
     * @param ledgerAccount Sachkonto des Umsatzes (Konto)
     * @param bankAccount   Sachkonto des Bankkontos (Gegenkonto)
     */
    public record Line(LocalDate date, BigDecimal amount, String ledgerAccount, String bankAccount, String text) {
    }

    private DatevBookingBatchWriter() {
    }

    /** Ganze Datei als Text; vor dem Schreiben mit {@link #encode} in Windows-1252 wandeln. */
    public static String write(Header header, List<Line> lines, LocalDateTime createdAt) {
        StringBuilder out = new StringBuilder();
        out.append(headerLine(header, createdAt)).append("\r\n");
        out.append(String.join(SEPARATOR, COLUMNS)).append("\r\n");
        for (Line line : lines) {
            if (line.amount().signum() != 0) {
                out.append(bookingLine(line)).append("\r\n");
            }
        }
        return out.toString();
    }

    static String headerLine(Header header, LocalDateTime createdAt) {
        return String.join(SEPARATOR,
                quoted("EXTF"),                                   // 1 Kennzeichen
                "700",                                            // 2 Versionsnummer
                "21",                                             // 3 Formatkategorie
                quoted("Buchungsstapel"),                         // 4 Formatname
                "13",                                             // 5 Formatversion
                createdAt.format(CREATED),                        // 6 Erzeugt am
                "",                                               // 7 Importiert
                quoted("RE"),                                     // 8 Herkunft
                quoted(""),                                       // 9 Exportiert von
                quoted(""),                                       // 10 Importiert von
                header.consultantNumber(),                        // 11 Beraternummer
                header.clientNumber(),                            // 12 Mandantennummer
                header.from().withDayOfYear(1).format(DAY),       // 13 WJ-Beginn (Wirtschaftsjahr = Kalenderjahr)
                Integer.toString(header.ledgerLength()),          // 14 Sachkontenlänge
                header.from().format(DAY),                        // 15 Datum vom
                header.to().format(DAY),                          // 16 Datum bis
                quoted(shorten(header.title(), TITLE_MAX)),       // 17 Bezeichnung
                quoted(""),                                       // 18 Diktatkürzel
                "1",                                              // 19 Buchungstyp: Finanzbuchführung
                "0",                                              // 20 Rechnungslegungszweck: unabhängig
                "0",                                              // 21 Festschreibung: keine
                quoted(header.currency()),                        // 22 WKZ
                "",                                               // 23 reserviert
                quoted(""),                                       // 24 Derivatskennzeichen
                "",                                               // 25 reserviert
                "",                                               // 26 reserviert
                header.chartCode() == null ? "" : header.chartCode(), // 27 Sachkontenrahmen
                "",                                               // 28 ID der Branchenlösung
                "",                                               // 29 reserviert
                quoted(""),                                       // 30 reserviert
                quoted(""));                                      // 31 Anwendungsinformation
    }

    static String bookingLine(Line line) {
        List<String> fields = new ArrayList<>(COLUMNS.size());
        for (int i = 0; i < COLUMNS.size(); i++) {
            fields.add(quoted(""));
        }
        Arrays.stream(PLAIN_EMPTY).forEach(i -> fields.set(i, ""));
        Arrays.stream(ZERO).forEach(i -> fields.set(i, "0"));
        fields.set(0, amount(line.amount()));                                   // Umsatz ohne Vorzeichen
        // Soll/Haben aus Sicht des Kontos (Sachkonto des Umsatzes): Ausgang vom Bankkonto = Soll
        fields.set(1, quoted(line.amount().signum() < 0 ? "S" : "H"));
        fields.set(6, line.ledgerAccount());                                    // Konto
        fields.set(7, line.bankAccount());                                      // Gegenkonto
        fields.set(9, line.date().format(DOCUMENT_DATE));                       // Belegdatum TTMM
        fields.set(13, quoted(shorten(line.text(), TEXT_MAX)));                 // Buchungstext
        return String.join(SEPARATOR, fields);
    }

    /** Betrag ohne Vorzeichen und ohne Tausenderpunkt, zwei Nachkommastellen mit Komma: {@code 1234,56}. */
    static String amount(BigDecimal amount) {
        return amount.abs().setScale(2, RoundingMode.HALF_UP).toPlainString().replace('.', ',');
    }

    /** Sachkontenrahmen aus dem Namen des Kontenplans ({@code SKR03} → {@code 03}), sonst {@code null}. */
    public static String chartCode(String chartName) {
        if (chartName == null) {
            return null;
        }
        String name = chartName.toUpperCase(Locale.ROOT).replace(" ", "");
        if (name.contains("SKR03")) {
            return "03";
        }
        if (name.contains("SKR04")) {
            return "04";
        }
        return null;
    }

    /** Text für die Datei: in Windows-1252 darstellbar (siehe {@link #sanitize}) und als Bytes. */
    public static byte[] encode(String content) {
        return sanitize(content).getBytes(CHARSET);
    }

    /**
     * Gedankenstriche und Minuszeichen werden zu {@code -}; Zeichen, die Windows-1252 nicht kennt, zur
     * NFKC-Entsprechung, zuletzt {@code ?}.
     */
    static String sanitize(String input) {
        CharsetEncoder encoder = CHARSET.newEncoder();
        StringBuilder out = new StringBuilder(input.length());
        input.codePoints().forEach(cp -> {
            String s = new String(Character.toChars(cp));
            if (cp == 0x2010 || cp == 0x2011 || cp == 0x2012 || cp == 0x2013 || cp == 0x2014 || cp == 0x2212) {
                out.append('-'); // wie im erprobten Export: auch die in Windows-1252 vorhandenen Striche
            } else if (encoder.canEncode(s)) {
                out.append(s);
            } else {
                String normalized = Normalizer.normalize(s, Normalizer.Form.NFKC);
                out.append(!normalized.isEmpty() && encoder.canEncode(normalized) ? normalized : "?");
            }
        });
        return out.toString();
    }

    /** In Anführungszeichen, innere verdoppelt; Zeilenumbrüche werden zu Leerzeichen. */
    static String quoted(String text) {
        String value = text == null ? "" : text.replaceAll("[\\r\\n]+", " ");
        return "\"" + value.replace("\"", "\"\"") + "\"";
    }

    private static String shorten(String text, int max) {
        if (text == null) {
            return "";
        }
        String value = text.strip().replaceAll("\\s+", " ");
        return value.length() <= max ? value : value.substring(0, max).strip();
    }
}
