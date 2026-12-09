package de.bankdesk.service.filter;

import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Aufbereiteter SEPA-Verwendungszweck: der eigentliche Text ({@code SVWZ+}) ohne Steuerkürzel und die übrigen
 * Angaben des strukturierten Verwendungszwecks (DFÜ-Abkommen, Anlage 3) als eigene Felder. {@code text} ist nie
 * {@code null}; die übrigen Felder sind {@code null}, wenn sie fehlen oder {@code NOTPROVIDED} sind.
 *
 * @param endToEndRef      {@code EREF+} Ende-zu-Ende-Referenz
 * @param customerRef      {@code KREF+} Kundenreferenz
 * @param mandateRef       {@code MREF+} Mandatsreferenz (Lastschrift)
 * @param creditorId       {@code CRED+} Gläubiger-ID (Lastschrift)
 * @param ultimateDebtor   {@code ABWA+} abweichender Auftraggeber
 * @param ultimateCreditor {@code ABWE+} abweichender Empfänger
 */
public record SepaPurpose(String text, String endToEndRef, String customerRef, String mandateRef, String creditorId,
                          String ultimateDebtor, String ultimateCreditor) {

    /** Länge einer Verwendungszweck-Zeile in MT940 (Feld 86, Unterfelder ?20 bis ?29 und ?60 bis ?63). */
    static final int MT940_LINE_LENGTH = 27;

    /** Kürzel nur am Wortanfang, damit z. B. „BICYCLE+“ oder „KREDITKARTE“ nicht zählen. */
    private static final Pattern TAG = Pattern.compile(
            "(?<![\\p{L}\\p{N}])(EREF|KREF|MREF|CRED|DEBT|COAM|OAMT|SVWZ|ABWA|ABWE|IBAN|BIC)\\+");
    private static final Pattern WHITESPACE = Pattern.compile("\\s+");

    /** Zerlegt den Verwendungszweck; ohne Kürzel ist {@code text} der ganze (getrimmte) Text. */
    public static SepaPurpose parse(String raw) {
        String purpose = raw == null ? "" : collapse(raw);
        Matcher matcher = TAG.matcher(purpose);
        if (!matcher.find()) {
            return new SepaPurpose(purpose, null, null, null, null, null, null);
        }
        String prefix = collapse(purpose.substring(0, matcher.start()));
        Map<String, String> values = new HashMap<>();
        String tag = matcher.group(1);
        int valueStart = matcher.end();
        while (matcher.find()) {
            values.merge(tag, purpose.substring(valueStart, matcher.start()), (a, b) -> a + " " + b);
            tag = matcher.group(1);
            valueStart = matcher.end();
        }
        values.merge(tag, purpose.substring(valueStart), (a, b) -> a + " " + b);

        String svwz = value(values, "SVWZ");
        String text = prefix.isEmpty() ? (svwz == null ? "" : svwz) : svwz == null ? prefix : prefix + " " + svwz;
        return new SepaPurpose(text, value(values, "EREF"), value(values, "KREF"), value(values, "MREF"),
                value(values, "CRED"), value(values, "ABWA"), value(values, "ABWE"));
    }

    /**
     * Setzt die Verwendungszweck-Zeilen von MT940 zusammen. Banken füllen die Zeilen mit 27 Zeichen und trennen
     * dabei Wörter; eine volle Zeile ohne Leerzeichen am Ende wird deshalb ohne Leerzeichen angehängt, sonst mit
     * einem. Beginnt die nächste Zeile mit einem Kürzel (z. B. {@code SVWZ+}), immer mit Leerzeichen.
     *
     * <p>UNGEPRÜFT (gegen echte Bank): ob hbci4j die Zeilen ungekürzt liefert (Leerzeichen am Zeilenende erhalten);
     * ein Wort, das genau am Ende einer vollen Zeile endet, wird mit dem nächsten verbunden.
     */
    public static String joinLines(List<String> lines) {
        StringBuilder joined = new StringBuilder();
        String previous = null;
        for (String line : lines) {
            if (line == null || line.isBlank()) {
                continue;
            }
            if (previous != null) {
                boolean fullLine = previous.length() >= MT940_LINE_LENGTH
                        && !Character.isWhitespace(previous.charAt(previous.length() - 1));
                boolean startsWithTag = TAG.matcher(line.stripLeading()).lookingAt();
                if (!fullLine || startsWithTag || Character.isWhitespace(line.charAt(0))) {
                    joined.append(' ');
                }
            }
            joined.append(line);
            previous = line;
        }
        return collapse(joined.toString());
    }

    private static String value(Map<String, String> values, String tag) {
        String value = values.get(tag);
        if (value == null) {
            return null;
        }
        String collapsed = collapse(value);
        return collapsed.isEmpty() || collapsed.toUpperCase(Locale.ROOT).equals("NOTPROVIDED") ? null : collapsed;
    }

    private static String collapse(String text) {
        return WHITESPACE.matcher(text).replaceAll(" ").strip();
    }
}
