package de.bankdesk.service.filter;

import java.util.Map;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.regex.PatternSyntaxException;

/**
 * Suchen und Ersetzen im Verwendungszweck mit einem regulären Ausdruck, wie bei sed: Nur die Treffer werden ersetzt
 * (alle), der Rest bleibt stehen. In der Ersetzung setzen {@code $1}, {@code $2} … bzw. {@code ${name}} Gruppen ein,
 * {@code \$} steht für ein Dollarzeichen. Groß-/Kleinschreibung zählt nicht (wie bei den Bedingungen), {@code .} trifft
 * jedes Zeichen, auch einen Zeilenumbruch. Wie bei sed zählt ein leerer Treffer direkt hinter einem Treffer nicht:
 * {@code (.*)} ersetzt den ganzen Text einmal ({@link String#replaceAll} hängte die Ersetzung ein zweites Mal an).
 */
public final class PurposeReplacement {

    /** Höchstlänge des aufbereiteten Zwecks ({@code display_purpose}). */
    static final int MAX_LENGTH = 2000;

    private final Pattern pattern;
    private final String replacement;

    private PurposeReplacement(Pattern pattern, String replacement) {
        this.pattern = pattern;
        this.replacement = replacement;
    }

    /**
     * @param replacement Ersetzung, {@code null} = leer (Treffer löschen)
     * @throws PatternSyntaxException   wenn das Suchmuster ungültig ist
     * @throws IllegalArgumentException wenn die Ersetzung auf eine fehlende Gruppe verweist oder unvollständig ist
     */
    public static PurposeReplacement compile(String pattern, String replacement) {
        Pattern compiled = Pattern.compile(pattern, Pattern.CASE_INSENSITIVE | Pattern.UNICODE_CASE | Pattern.DOTALL);
        String text = replacement == null ? "" : replacement;
        checkReplacement(compiled, text);
        return new PurposeReplacement(compiled, text);
    }

    /**
     * Neuer Verwendungszweck für {@code text}, oder {@code null}, wenn das Muster nicht trifft oder sich nichts ändert
     * (auch wenn das Ergebnis leer wäre).
     */
    public String apply(String text) {
        String result = replace(text);
        return result == null || result.isEmpty() || result.equals(text.strip()) ? null : result;
    }

    /**
     * Ergebnis des Ersetzens (gekürzt, ohne Leerraum am Rand), auch wenn es leer oder unverändert ist; {@code null}
     * nur, wenn das Muster nicht trifft.
     */
    public String replace(String text) {
        if (text == null) {
            return null;
        }
        Matcher matcher = pattern.matcher(text);
        StringBuilder out = new StringBuilder();
        boolean found = false;
        int lastEnd = -1;
        while (matcher.find()) {
            if (matcher.start() == matcher.end() && matcher.start() == lastEnd) {
                continue; // leerer Treffer direkt hinter dem vorigen (wie sed)
            }
            found = true;
            matcher.appendReplacement(out, replacement);
            lastEnd = matcher.end();
        }
        if (!found) {
            return null;
        }
        matcher.appendTail(out);
        String result = out.toString().strip();
        if (result.length() > MAX_LENGTH) {
            result = result.substring(0, MAX_LENGTH).strip();
        }
        return result;
    }

    /** Prüft die Gruppenverweise, damit Fehler beim Speichern statt erst beim Abruf auffallen. */
    private static void checkReplacement(Pattern pattern, String replacement) {
        int groups = pattern.matcher("").groupCount();
        Map<String, Integer> named = pattern.namedGroups();
        int i = 0;
        while (i < replacement.length()) {
            char c = replacement.charAt(i);
            if (c == '\\') {
                if (i + 1 >= replacement.length()) {
                    throw new IllegalArgumentException("Die Ersetzung endet mit „\\“ (für ein „\\“ bitte „\\\\“).");
                }
                i += 2;
            } else if (c == '$') {
                if (i + 1 >= replacement.length()) {
                    throw new IllegalArgumentException("Die Ersetzung endet mit „$“ (für ein „$“ bitte „\\$“).");
                }
                char next = replacement.charAt(i + 1);
                if (next == '{') {
                    int end = replacement.indexOf('}', i + 2);
                    if (end < 0) {
                        throw new IllegalArgumentException("In der Ersetzung fehlt „}“ nach „${“.");
                    }
                    String name = replacement.substring(i + 2, end);
                    if (!named.containsKey(name)) {
                        throw new IllegalArgumentException("Die Gruppe ${" + name + "} gibt es im Suchmuster nicht.");
                    }
                    i = end + 1;
                } else if (Character.isDigit(next)) {
                    // wie Matcher: so viele Ziffern, wie eine vorhandene Gruppe ergeben
                    int number = next - '0';
                    if (number > groups) {
                        throw new IllegalArgumentException("Die Gruppe $" + number + " gibt es im Suchmuster nicht.");
                    }
                    i += 2;
                    while (i < replacement.length() && Character.isDigit(replacement.charAt(i))
                            && number * 10 + (replacement.charAt(i) - '0') <= groups) {
                        number = number * 10 + (replacement.charAt(i) - '0');
                        i++;
                    }
                } else {
                    throw new IllegalArgumentException("Nach „$“ muss in der Ersetzung eine Gruppennummer oder {Name} "
                            + "stehen (für ein „$“ bitte „\\$“).");
                }
            } else {
                i++;
            }
        }
    }
}
