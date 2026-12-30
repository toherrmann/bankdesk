package de.bankdesk.service;

import de.bankdesk.domain.Account;
import de.bankdesk.domain.Ibans;
import de.bankdesk.domain.LedgerRule;
import de.bankdesk.domain.RuleCondition;
import de.bankdesk.domain.RuleDirection;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.LedgerRuleRepository;
import de.bankdesk.service.filter.LedgerRuleFilter;
import de.bankdesk.service.filter.ImportFilterContext;
import de.bankdesk.service.filter.FilterableBooking;
import de.bankdesk.repo.BookingRepository;
import de.bankdesk.service.filter.PurposeReplacement;
import de.bankdesk.service.filter.RuleMatcher;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.regex.PatternSyntaxException;

/**
 * Sachkonten-Regeln pflegen (Import-Filter {@code LedgerRuleFilter}); nachträglich angewendet werden sie über
 * {@link ImportFilterService}.
 */
@Service
@Transactional
public class LedgerRuleService {

    /** Spaltenlänge von {@code ledger_rule.purpose} (wie {@code display_purpose}). */
    static final int MAX_PURPOSE = 2000;

    /** Spaltenlänge von {@code ledger_rule.purpose_pattern}. */
    static final int MAX_PURPOSE_PATTERN = 500;

    /**
     * Vorschau für Suchen und Ersetzen im Regel-Dialog: {@code result} = neuer Zweck, {@code null} ohne Treffer
     * bzw. ohne Änderung; {@code error} = Fehler in Muster oder Ersetzung; {@code note} = warum der Zweck ohne
     * Ergebnis unverändert bliebe (kein Treffer, Ergebnis gleich oder leer).
     */
    public record PurposePreview(String result, String error, String note) {

        public PurposePreview(String result, String error) {
            this(result, error, null);
        }
    }

    private final LedgerRuleRepository rules;
    private final AccountRepository accounts;
    private final BookingRepository bookings;
    private final LedgerRuleFilter filter;

    public LedgerRuleService(LedgerRuleRepository rules, AccountRepository accounts, BookingRepository bookings,
                             LedgerRuleFilter filter) {
        this.rules = rules;
        this.accounts = accounts;
        this.bookings = bookings;
        this.filter = filter;
    }

    /** Alle Regeln in ihrer Reihenfolge. */
    @Transactional(readOnly = true)
    public List<LedgerRuleView> rules() {
        return rules.findAllByOrderByPositionAscIdAsc().stream().map(LedgerRuleService::view).toList();
    }

    /**
     * Legt eine Regel an ({@code id == null}, am Ende der Liste) oder ändert sie.
     *
     * @return die ID der Regel
     * @throws ValidationException bei fehlenden oder ungültigen Eingaben
     */
    public long save(Long id, LedgerRuleForm form) {
        List<String> errors = new ArrayList<>();
        List<RuleCondition> conditions = new ArrayList<>();
        if (form.conditions().isEmpty()) {
            errors.add("Bitte mindestens eine Bedingung angeben.");
        }
        for (int i = 0; i < form.conditions().size(); i++) {
            String prefix = form.conditions().size() > 1 ? "Bedingung " + (i + 1) + ": " : "";
            conditions.add(checked(form.conditions().get(i), prefix, errors));
        }
        String number = null;
        boolean invalidNumber = false;
        try {
            number = LedgerAccountService.normalizeNumber(form.ledgerAccountNumber());
        } catch (ValidationException e) {
            errors.addAll(e.errors());
            invalidNumber = true;
        }
        String purposePattern = form.purposePattern() == null ? "" : form.purposePattern().strip();
        boolean replace = !purposePattern.isEmpty();
        // Die Ersetzung behält Leerzeichen am Rand nicht (das Ergebnis wird ohnehin bereinigt)
        String purpose = form.purpose() == null ? "" : form.purpose().strip();
        if (purpose.length() > MAX_PURPOSE) {
            errors.add((replace ? "Die Ersetzung" : "Der Verwendungszweck") + " ist zu lang (höchstens "
                    + MAX_PURPOSE + " Zeichen).");
        }
        if (purposePattern.length() > MAX_PURPOSE_PATTERN) {
            errors.add("Das Suchmuster für den Verwendungszweck ist zu lang (höchstens " + MAX_PURPOSE_PATTERN
                    + " Zeichen).");
        } else if (replace) {
            String error = replacementError(purposePattern, purpose);
            if (error != null) {
                errors.add(error);
            }
        }
        if (number == null && !invalidNumber && purpose.isEmpty() && !replace) {
            errors.add("Bitte ein Sachkonto oder einen Verwendungszweck angeben.");
        }
        Account account = form.accountId() == null ? null : accounts.findById(form.accountId()).orElse(null);
        if (form.accountId() != null && account == null) {
            errors.add("Das Bankkonto gibt es nicht mehr.");
        }
        if (!errors.isEmpty()) {
            throw new ValidationException(errors);
        }

        LedgerRule rule;
        if (id == null) {
            rule = new LedgerRule();
            rule.setPosition(rules.findMaxPosition() + 1);
        } else {
            rule = rule(id);
        }
        String name = form.name() == null ? "" : form.name().strip();
        rule.setName(name.isEmpty() ? null : name);
        rule.setAccount(account);
        rule.getConditions().clear();
        rule.getConditions().addAll(conditions);
        rule.setDirection(form.direction() == null ? RuleDirection.ANY : form.direction());
        rule.setLedgerAccountNumber(number);
        rule.setPurposePattern(replace ? purposePattern : null);
        rule.setPurpose(replace ? purpose : purpose.isEmpty() ? null : purpose);
        rule.setEnabled(form.enabled());
        return rules.save(rule).getId();
    }

    /**
     * Vorschau für Suchen und Ersetzen: wendet Muster und Ersetzung auf {@code sample} an. Ohne Muster oder Beispiel
     * ein leeres Ergebnis ohne Fehler.
     */
    @Transactional(propagation = Propagation.NOT_SUPPORTED)
    public PurposePreview previewPurpose(String pattern, String replacement, String sample) {
        String trimmed = pattern == null ? "" : pattern.strip();
        if (trimmed.isEmpty()) {
            return new PurposePreview(null, null);
        }
        String error = replacementError(trimmed, replacement == null ? "" : replacement.strip());
        if (error != null) {
            return new PurposePreview(null, error);
        }
        if (sample == null || sample.isBlank()) {
            return new PurposePreview(null, null);
        }
        PurposeReplacement compiled = PurposeReplacement.compile(trimmed, replacement == null ? "" : replacement.strip());
        String result = compiled.apply(sample);
        if (result != null) {
            return new PurposePreview(result, null);
        }
        String replaced = compiled.replace(sample);
        String note = replaced == null ? "Kein Treffer – der Zweck bliebe unverändert."
                : replaced.isEmpty() ? "Treffer, aber das Ergebnis wäre leer – der Zweck bliebe unverändert."
                : "Treffer, aber keine Änderung – der Zweck bliebe unverändert.";
        return new PurposePreview(null, null, note);
    }

    /** Fehlertext zu Suchmuster und Ersetzung, {@code null} = in Ordnung. */
    private static String replacementError(String pattern, String replacement) {
        try {
            PurposeReplacement.compile(pattern, replacement);
            return null;
        } catch (PatternSyntaxException e) {
            return "Ungültiger regulärer Ausdruck im Verwendungszweck: " + e.getDescription();
        } catch (IllegalArgumentException e) {
            return e.getMessage();
        }
    }

    /** Prüft eine Bedingung (Fehler mit {@code prefix}) und liefert sie mit bereinigtem Suchtext. */
    private static RuleCondition checked(RuleCondition condition, String prefix, List<String> errors) {
        if (condition.field() == null) {
            errors.add(prefix + "Bitte ein Feld wählen.");
        }
        if (condition.operator() == null) {
            errors.add(prefix + "Bitte einen Vergleich wählen.");
        }
        String pattern = condition.pattern() == null ? "" : condition.pattern().strip();
        if (pattern.isEmpty()) {
            errors.add(prefix + "Bitte einen Suchtext eingeben.");
        } else if (pattern.length() > 500) {
            errors.add(prefix + "Der Suchtext ist zu lang (höchstens 500 Zeichen).");
        } else if (condition.field() != null && condition.operator() != null) {
            try {
                new RuleMatcher(condition.field(), condition.operator(), pattern, RuleDirection.ANY);
            } catch (PatternSyntaxException e) {
                errors.add(prefix + "Der reguläre Ausdruck ist ungültig: " + e.getDescription());
            }
        }
        return new RuleCondition(condition.field(), condition.operator(), pattern);
    }

    /**
     * Wendet nur diese Regel auf die vorhandenen Umsätze ihres Kontos (bzw. aller Konten) an, wo sie die erste
     * passende ist; vorhandene Sachkonten und schon geänderte Verwendungszwecke bleiben. Nur Datenbank.
     *
     * @return Anzahl geänderter Umsätze (0 für eine deaktivierte Regel)
     */
    public int apply(long id) {
        LedgerRule rule = rule(id);
        if (!rule.isEnabled()) {
            return 0;
        }
        List<Account> targets = rule.getAccount() == null ? accounts.findAll() : List.of(rule.getAccount());
        int changed = 0;
        for (Account account : targets) {
            List<FilterableBooking> entries = bookings.findByAccountIdOrderByBookingDateDescIdDesc(account.getId())
                    .stream().map(FilterableBooking::new).toList();
            if (!entries.isEmpty()) {
                changed += filter.apply(entries, new ImportFilterContext(account.getId(),
                        ImportFilterContext.Trigger.REAPPLY), id);
            }
        }
        return changed;
    }

    public void delete(long id) {
        rules.deleteById(id);
    }

    /**
     * Verschiebt die Regel um eine Stelle nach oben ({@code -1}) oder unten ({@code +1}); am Rand passiert nichts.
     * Die Positionen werden dabei lückenlos neu vergeben.
     */
    public void move(long id, int direction) {
        List<LedgerRule> ordered = new ArrayList<>(rules.findAllByOrderByPositionAscIdAsc());
        int index = -1;
        for (int i = 0; i < ordered.size(); i++) {
            if (ordered.get(i).getId() == id) {
                index = i;
            }
        }
        if (index < 0) {
            throw new NoSuchElementException("Regel nicht gefunden: " + id);
        }
        int target = index + Integer.signum(direction);
        if (target < 0 || target >= ordered.size() || target == index) {
            return;
        }
        ordered.add(target, ordered.remove(index));
        for (int i = 0; i < ordered.size(); i++) {
            ordered.get(i).setPosition(i + 1);
        }
    }

    private LedgerRule rule(long id) {
        return rules.findById(id).orElseThrow(() -> new NoSuchElementException("Regel nicht gefunden: " + id));
    }

    private static LedgerRuleView view(LedgerRule rule) {
        Account account = rule.getAccount();
        return new LedgerRuleView(rule.getId(), rule.getPosition(), rule.getName(),
                account == null ? null : account.getId(), account == null ? null : label(account),
                List.copyOf(rule.getConditions()), rule.getDirection(),
                rule.getLedgerAccountNumber(), rule.isEnabled(), rule.getPurpose(),
                rule.getPurposePattern());
    }

    private static String label(Account account) {
        String name = account.getName() == null || account.getName().isBlank() ? account.getAccountType()
                : account.getName();
        String identifier = Ibans.formatIdentifier(account.identifier());
        if (name == null || name.isBlank()) {
            return identifier;
        }
        return identifier.isEmpty() ? name : name + " · " + identifier;
    }
}
