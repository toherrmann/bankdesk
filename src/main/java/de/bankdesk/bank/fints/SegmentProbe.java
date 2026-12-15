package de.bankdesk.bank.fints;

import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Diagnose der Kreditkarten-Segmente (FinTS G112: HKKKU/HKKKS), die hbci4j noch nicht kennt. Liest die
 * entschlüsselten Bank-Nachrichten im Klartext und schreibt für die Kartensegmente nur deren Aufbau ins Log, damit
 * sich die Syntax-Erweiterung danach richten kann.
 *
 * <ul>
 *   <li>Parametersegmente der BPD ({@code HIKKUS}, {@code HIKKSS}, auch die DK-Varianten {@code DI…}) mit Werten: Sie
 *       enthalten nur Bankparameter (Version, Zeitraum, J/N-Schalter), keine Kundendaten.</li>
 *   <li>Antwortsegmente ({@code HIKKU}, {@code HIKKS}) nur als Struktur: je Datenelement eine Klasse und die Länge,
 *       nie der Wert (Kartennummer, Beträge, Händler).</li>
 * </ul>
 *
 * Nur aktiv mit {@code bankdesk.fints.segment-probe=true}, eingehängt als hbci4j-Rewriter
 * ({@code org.kapott.hbci.rewrite.RBankDeskSegmentProbe}).
 */
@Slf4j
public final class SegmentProbe {

    /** Parametersegmente: Werte werden geloggt. */
    static final Set<String> PARAMETER_SEGMENTS = Set.of("HIKKUS", "HIKKSS", "DIKKUS", "DIKKSS");

    /** Antwortsegmente: nur die Struktur wird geloggt. */
    static final Set<String> RESPONSE_SEGMENTS = Set.of("HIKKU", "HIKKS", "DIKKU", "DIKKS");

    private SegmentProbe() {
    }

    /** Depot-Antworten (MT535 Bestand, MT536 Umsätze): nur die SWIFT-Feldkennungen werden geloggt. */
    static final Set<String> SWIFT_SEGMENTS = Set.of("HIWPD", "HIWDU");

    /** Untersucht eine Klartext-Nachricht und loggt die gefundenen Karten- und Depotsegmente. */
    public static void inspect(String message) {
        for (String line : describe(message)) {
            log.info("Kartensegment: {}", line);
        }
        for (String line : describeSwift(message)) {
            log.info("Depotsegment: {}", line);
        }
    }

    /**
     * Aufbau der SWIFT-Daten in Depot-Antworten: je Block ({@code :16R:} … {@code :16S:}) die Feldkennungen mit
     * Qualifier und der Form des Werts, z. B. {@code 98A::PRIC//N8} oder {@code 90B::MRKT//A16}, nie der Wert selbst
     * (ISIN, Stückzahl, Kurs). Gleich aufgebaute Blöcke erscheinen einmal mit Anzahl.
     */
    static List<String> describeSwift(String message) {
        List<String> lines = new ArrayList<>();
        if (message == null) {
            return lines;
        }
        for (String code : SWIFT_SEGMENTS) {
            int from = 0;
            while ((from = message.indexOf("'" + code + ":", from)) >= 0) {
                int at = message.indexOf('@', from);
                int end = at < 0 ? -1 : message.indexOf('@', at + 1);
                int segmentEnd = message.indexOf('\'', from + 1);
                from++;
                if (at < 0 || end < 0 || (segmentEnd >= 0 && segmentEnd < at)
                        || !message.substring(at + 1, end).matches("\\d+")) {
                    continue;
                }
                int length = Integer.parseInt(message.substring(at + 1, end));
                String swift = message.substring(end + 1, Math.min(message.length(), end + 1 + length));
                java.util.Map<String, Integer> blocks = new java.util.LinkedHashMap<>();
                java.util.Deque<StringBuilder> open = new java.util.ArrayDeque<>();
                for (String raw : swift.split("\r?\n")) {
                    java.util.regex.Matcher m = java.util.regex.Pattern
                            .compile("^:(\\d{2}[A-Z]?):(.*)$").matcher(raw.strip());
                    if (!m.matches()) {
                        continue;
                    }
                    String tag = m.group(1);
                    String value = m.group(2);
                    if (tag.equals("16R")) {
                        open.push(new StringBuilder(value.strip()).append(':'));
                    } else if (tag.equals("16S")) {
                        if (!open.isEmpty()) {
                            blocks.merge(open.pop().toString(), 1, Integer::sum);
                        }
                    } else if (!open.isEmpty()) {
                        open.peek().append(' ').append(tag).append(swiftShape(value));
                    }
                }
                blocks.forEach((block, count) -> lines.add(code + " " + (count > 1 ? count + "× " : "") + block));
            }
        }
        return lines;
    }

    /**
     * Qualifier ({@code :PRIC//}) bleibt, der Wert dahinter nur als Form: {@code N<n>} reine Ziffern (Datum N8, Datum
     * mit Uhrzeit N14), {@code Z} Zahl mit Komma, {@code A} Text, {@code -} leer; Längen nur bei Ziffern, damit
     * gleich aufgebaute Blöcke zusammenfallen.
     */
    static String swiftShape(String value) {
        java.util.regex.Matcher q = java.util.regex.Pattern.compile("^:([A-Z0-9]{4}//?)(.*)$").matcher(value);
        if (q.matches()) {
            return "::" + q.group(1) + swiftClass(q.group(2));
        }
        return "=" + swiftClass(value);
    }

    private static String swiftClass(String value) {
        String plain = value.replace("/", "");
        if (plain.isEmpty()) {
            return "-";
        }
        if (plain.matches("\\d+")) {
            return "N" + plain.length();
        }
        return plain.matches("[A-Z]{0,4}\\d*,\\d*") ? "Z" : "A";
    }

    /** Beschreibung der Kartensegmente einer Nachricht, eine Zeile je Segment (für Log und Tests). */
    static List<String> describe(String message) {
        List<String> lines = new ArrayList<>();
        if (message == null || message.isEmpty()) {
            return lines;
        }
        for (List<List<String>> segment : parse(message)) {
            if (segment.isEmpty() || segment.get(0).isEmpty()) {
                continue;
            }
            List<String> head = segment.get(0);
            String code = head.get(0);
            String version = head.size() > 2 ? head.get(2) : "?";
            if (PARAMETER_SEGMENTS.contains(code)) {
                lines.add(code + " v" + version + " " + render(segment, true));
            } else if (RESPONSE_SEGMENTS.contains(code)) {
                lines.add(code + " v" + version + " " + render(segment, false));
            }
        }
        return lines;
    }

    /** Gruppen ab der zweiten (die erste ist der Segmentkopf), getrennt durch „+“, Elemente durch „:“. */
    private static String render(List<List<String>> segment, boolean withValues) {
        List<String> groups = new ArrayList<>();
        for (List<String> group : segment.subList(1, segment.size())) {
            List<String> elements = new ArrayList<>();
            for (String element : group) {
                elements.add(withValues ? element : shape(element));
            }
            groups.add(String.join(":", elements));
        }
        return String.join("+", groups);
    }

    /**
     * Aufbau eines Datenelements ohne Wert: {@code -} leer, {@code N<n>} Ziffern, {@code Z<n>} Betrag mit Komma,
     * {@code J}/{@code N} bleiben als Schalter erkennbar (ein Zeichen), {@code B<n>} binär, sonst {@code A<n>} Text.
     */
    static String shape(String element) {
        if (element.isEmpty()) {
            return "-";
        }
        int length = element.length();
        if (element.startsWith("@")) {
            return "B" + length;
        }
        if (element.matches("\\d+")) {
            return "N" + length;
        }
        if (element.matches("\\d+,\\d*")) {
            return "Z" + length;
        }
        if (element.equals("J") || element.equals("N")) {
            return element;
        }
        return "A" + length;
    }

    /**
     * Zerlegt eine FinTS-Nachricht in Segmente → Gruppen → Elemente. Beachtet das Freigabezeichen {@code ?} und
     * Binärdaten {@code @<Länge>@…}, deren Inhalt nicht zerlegt wird (er bleibt als {@code @<Länge>@} stehen).
     */
    static List<List<List<String>>> parse(String message) {
        List<List<List<String>>> segments = new ArrayList<>();
        List<List<String>> groups = new ArrayList<>();
        List<String> elements = new ArrayList<>();
        StringBuilder element = new StringBuilder();
        int i = 0;
        while (i < message.length()) {
            char c = message.charAt(i);
            if (c == '?' && i + 1 < message.length()) {
                element.append(message.charAt(i + 1));
                i += 2;
                continue;
            }
            if (c == '@' && element.isEmpty()) {
                int end = message.indexOf('@', i + 1);
                if (end > i + 1 && message.substring(i + 1, end).matches("\\d+")) {
                    int length = Integer.parseInt(message.substring(i + 1, end));
                    element.append('@').append(length).append('@');
                    i = Math.min(message.length(), end + 1 + length);
                    continue;
                }
            }
            switch (c) {
                case ':' -> {
                    elements.add(element.toString());
                    element.setLength(0);
                }
                case '+' -> {
                    elements.add(element.toString());
                    element.setLength(0);
                    groups.add(elements);
                    elements = new ArrayList<>();
                }
                case '\'' -> {
                    elements.add(element.toString());
                    element.setLength(0);
                    groups.add(elements);
                    elements = new ArrayList<>();
                    segments.add(groups);
                    groups = new ArrayList<>();
                }
                default -> element.append(c);
            }
            i++;
        }
        return segments;
    }
}
