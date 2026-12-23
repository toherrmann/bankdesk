package de.bankdesk.service;

import de.bankdesk.domain.Account;
import de.bankdesk.domain.Ibans;
import de.bankdesk.domain.LedgerRule;
import de.bankdesk.domain.RuleCondition;
import de.bankdesk.domain.RuleDirection;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.LedgerRuleRepository;
import de.bankdesk.service.filter.RuleMatcher;
import org.springframework.stereotype.Service;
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

    private final LedgerRuleRepository rules;
    private final AccountRepository accounts;

    public LedgerRuleService(LedgerRuleRepository rules, AccountRepository accounts) {
        this.rules = rules;
        this.accounts = accounts;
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
        try {
            number = LedgerAccountService.normalizeNumber(form.ledgerAccountNumber());
            if (number == null) {
                errors.add("Bitte ein Sachkonto eingeben.");
            }
        } catch (ValidationException e) {
            errors.addAll(e.errors());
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
        rule.setEnabled(form.enabled());
        return rules.save(rule).getId();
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
                rule.getLedgerAccountNumber(), rule.isEnabled());
    }

    private static String label(Account account) {
        String name = account.getName() == null || account.getName().isBlank() ? account.getAccountType()
                : account.getName();
        String identifier = Ibans.format(account.identifier());
        if (name == null || name.isBlank()) {
            return identifier;
        }
        return identifier.isEmpty() ? name : name + " · " + identifier;
    }
}
