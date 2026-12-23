package de.bankdesk.service;

import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.ChartOfAccounts;
import de.bankdesk.domain.LedgerAccount;
import de.bankdesk.repo.BookingRepository;
import de.bankdesk.repo.LedgerAccountRepository;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.Comparator;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/** Ordnet Umsätzen ein Sachkonto zu; die Bezeichnung kommt aus dem Kontenplan des Bankkontos. */
@Service
@Transactional
public class LedgerAccountService {

    private static final Pattern NUMBER = Pattern.compile("\\d{1,10}");
    /** Suchtext: Buchstaben, dazu Leerzeichen, Bindestrich, Punkt und Schrägstrich, keine Ziffern. */
    private static final Pattern SEARCH_TEXT = Pattern.compile("[\\p{L} .\\-/]+");
    private static final Pattern WORDS = Pattern.compile("\\s+");
    private static final int MIN_SEARCH_LETTERS = 2;
    /** Höchstzahl der Treffer in der Vorschlagsliste. */
    public static final int MAX_SUGGESTIONS = 15;

    private final BookingRepository bookings;
    private final LedgerAccountRepository ledgerAccounts;

    public LedgerAccountService(BookingRepository bookings, LedgerAccountRepository ledgerAccounts) {
        this.bookings = bookings;
        this.ledgerAccounts = ledgerAccounts;
    }

    /**
     * Prüft eine eingegebene Sachkontonummer: getrimmt, leer wird {@code null}, sonst nur Ziffern (höchstens 10).
     *
     * @throws ValidationException wenn die Eingabe keine Kontonummer ist
     */
    public static String normalizeNumber(String input) {
        String number = input == null || input.isBlank() ? null : input.strip();
        if (number != null && !NUMBER.matcher(number).matches()) {
            throw new ValidationException(List.of("Die Kontonummer darf nur aus Ziffern bestehen (höchstens 10)."));
        }
        return number;
    }

    /**
     * Setzt die Sachkontonummer eines Umsatzes. Leere Eingabe entfernt die Zuordnung. Nummern, die im
     * Kontenplan des Bankkontos fehlen (oder das Konto hat keinen), werden trotzdem gespeichert; die
     * Bezeichnung bleibt dann leer.
     *
     * @return die aktualisierte Zeile
     * @throws ValidationException wenn die Eingabe keine Kontonummer ist
     */
    public BookingRow assign(long bookingId, String input) {
        String number = normalizeNumber(input);
        BookingEntry entry = bookings.findById(bookingId)
                .orElseThrow(() -> new IllegalArgumentException("Umsatz nicht gefunden: " + bookingId));
        entry.setLedgerAccountNumber(number);
        ChartOfAccounts chart = entry.getAccount().getChartOfAccounts();
        String name = number == null || chart == null ? null
                : ledgerAccounts.findByChartOfAccountsIdAndNumber(chart.getId(), number)
                        .map(LedgerAccount::getName).orElse(null);
        return BookingRow.of(entry, name);
    }

    /**
     * Entfernt die Sachkonten der Umsätze („Sachkonten löschen“ in der Umsatztabelle). Unbekannte IDs (z. B.
     * Vormerkungen mit ID 0) werden übergangen.
     *
     * @return Anzahl der Umsätze, die ein Sachkonto hatten
     */
    @Transactional
    public int clearLedgerAccounts(Collection<Long> bookingIds) {
        int cleared = 0;
        for (BookingEntry entry : bookings.findAllById(bookingIds)) {
            if (entry.getLedgerAccountNumber() != null) {
                entry.setLedgerAccountNumber(null);
                cleared++;
            }
        }
        return cleared;
    }

    /**
     * Bezeichnung des Sachkontos zur (auch unvollständig) eingegebenen Nummer, für die Anzeige während der
     * Eingabe (Regel-Dialog, Umsatztabelle). Mit Kontenplan nur aus diesem Plan; ohne aus allen Plänen,
     * dann mit dem Namen des Plans, z. B. {@code Miete (SKR03) · Grundstücksaufwendungen (SKR04)}.
     *
     * @return leer, wenn die Eingabe keine Nummer ist oder kein Sachkonto sie hat
     */
    @Transactional(readOnly = true)
    public Optional<String> ledgerAccountName(Long chartId, String input) {
        String number = input == null ? "" : input.strip();
        if (!NUMBER.matcher(number).matches()) {
            return Optional.empty();
        }
        if (chartId != null) {
            return ledgerAccounts.findByChartOfAccountsIdAndNumber(chartId, number).map(LedgerAccount::getName);
        }
        String names = ledgerAccounts.findByNumberOrderByChartOfAccountsNameAsc(number).stream()
                .map(l -> l.getName() + " (" + l.getChartOfAccounts().getName() + ")")
                .collect(Collectors.joining(" · "));
        return names.isEmpty() ? Optional.empty() : Optional.of(names);
    }

    /**
     * Ob die Eingabe ein Suchtext für die Suche nach Bezeichnung ist: keine Ziffern, nur Buchstaben (dazu
     * Leerzeichen, Bindestrich, Punkt, Schrägstrich) und mindestens zwei Buchstaben.
     */
    public static boolean isSearchText(String input) {
        if (input == null || !SEARCH_TEXT.matcher(input).matches()) {
            return false;
        }
        return input.codePoints().filter(Character::isLetter).count() >= MIN_SEARCH_LETTERS;
    }

    /**
     * Sachkonten, deren Bezeichnung alle Wörter der Eingabe enthält (ohne Groß-/Kleinschreibung), für die
     * Vorschlagsliste bei der Eingabe. Mit Kontenplan nur aus diesem Plan, ohne aus allen Plänen (dann mit dem
     * Namen des Plans). Bezeichnungen,
     * die mit dem ersten Wort beginnen, kommen zuerst, sonst nach Nummer; höchstens {@link #MAX_SUGGESTIONS}.
     *
     * @return leer, wenn die Eingabe kein {@linkplain #isSearchText Suchtext} ist
     */
    @Transactional(readOnly = true)
    public List<LedgerAccountSuggestion> search(Long chartId, String input) {
        if (!isSearchText(input)) {
            return List.of();
        }
        List<String> words = WORDS.splitAsStream(lower(input.strip())).filter(w -> !w.isEmpty()).toList();
        List<LedgerAccount> candidates = chartId != null
                ? ledgerAccounts.findByChartOfAccountsIdOrderByNumberAsc(chartId)
                : ledgerAccounts.findAllByOrderByNumberAscChartOfAccountsNameAsc();
        String first = words.getFirst();
        return candidates.stream()
                .filter(l -> words.stream().allMatch(lower(l.getName())::contains))
                .sorted(Comparator.comparing((LedgerAccount l) -> !lower(l.getName()).startsWith(first)))
                .limit(MAX_SUGGESTIONS)
                .map(l -> new LedgerAccountSuggestion(l.getNumber(), l.getName(),
                        chartId == null ? l.getChartOfAccounts().getName() : null))
                .toList();
    }

    private static String lower(String text) {
        return text.toLowerCase(Locale.GERMAN);
    }
}
