package de.bankdesk.service;

import java.util.List;
import java.util.Locale;
import java.util.function.Predicate;
import java.util.regex.Pattern;

/**
 * Filter der Sachkonten im Bereich „Kontenpläne“ (Suchfeld), angewendet über eine {@code FilteredList}. Wirkt ab
 * zwei Zeichen. Jedes Wort der Eingabe muss passen: Wörter aus Ziffern am Anfang der Kontonummer, sonst in der
 * Bezeichnung (ohne Groß-/Kleinschreibung).
 *
 * @param words Suchwörter in Kleinschreibung, leer = alle Sachkonten
 */
public record LedgerAccountFilter(List<String> words) implements Predicate<LedgerAccountView> {

    public static final LedgerAccountFilter NONE = new LedgerAccountFilter(List.of());
    private static final int MIN_LENGTH = 2;
    private static final Pattern WORDS = Pattern.compile("\\s+");
    private static final Pattern DIGITS = Pattern.compile("\\d+");

    public LedgerAccountFilter {
        words = List.copyOf(words);
    }

    /** Filter zur Eingabe im Suchfeld; unter zwei Zeichen (ohne Leerraum) {@link #NONE}. */
    public static LedgerAccountFilter of(String input) {
        String text = input == null ? "" : input.strip().toLowerCase(Locale.GERMAN);
        if (text.replaceAll("\\s", "").length() < MIN_LENGTH) {
            return NONE;
        }
        return new LedgerAccountFilter(WORDS.splitAsStream(text).filter(w -> !w.isEmpty()).toList());
    }

    /** Ob der Filter Sachkonten ausblendet. */
    public boolean active() {
        return !words.isEmpty();
    }

    @Override
    public boolean test(LedgerAccountView account) {
        String name = account.name() == null ? "" : account.name().toLowerCase(Locale.GERMAN);
        return words.stream().allMatch(word -> DIGITS.matcher(word).matches()
                ? account.number().startsWith(word)
                : name.contains(word));
    }
}
