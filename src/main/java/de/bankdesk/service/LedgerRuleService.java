package de.bankdesk.service;

import de.bankdesk.domain.Account;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.Ibans;
import de.bankdesk.domain.LedgerAccount;
import de.bankdesk.domain.LedgerRule;
import de.bankdesk.domain.RuleDirection;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.BookingRepository;
import de.bankdesk.repo.LedgerAccountRepository;
import de.bankdesk.repo.LedgerRuleRepository;
import de.bankdesk.service.filter.ImportFilterChain;
import de.bankdesk.service.filter.ImportFilterContext;
import de.bankdesk.service.filter.RuleMatcher;
import lombok.extern.slf4j.Slf4j;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.util.ArrayList;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.Optional;
import java.util.regex.Pattern;
import java.util.stream.Collectors;
import java.util.regex.PatternSyntaxException;

/**
 * Sachkonten-Regeln pflegen (Import-Filter {@code LedgerRuleFilter}) und die Import-Filter nachträglich auf
 * vorhandene Umsätze anwenden.
 */
@Slf4j
@Service
@Transactional
public class LedgerRuleService {

    private final LedgerRuleRepository rules;
    private final AccountRepository accounts;
    private static final Pattern NUMBER = Pattern.compile("\\d{1,10}");

    private final BookingRepository bookings;
    private final LedgerAccountRepository ledgerAccounts;
    private final ImportFilterChain filters;

    public LedgerRuleService(LedgerRuleRepository rules, AccountRepository accounts, BookingRepository bookings,
                             LedgerAccountRepository ledgerAccounts, ImportFilterChain filters) {
        this.rules = rules;
        this.accounts = accounts;
        this.bookings = bookings;
        this.ledgerAccounts = ledgerAccounts;
        this.filters = filters;
    }

    /**
     * Bezeichnung des Sachkontos zur (auch unvollständig) eingegebenen Nummer, für die Anzeige im Regel-Dialog.
     * Mit Kontenplan nur aus diesem Plan; ohne (Regel für alle Konten oder Konto ohne Plan) aus allen Plänen,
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
        if (form.field() == null) {
            errors.add("Bitte ein Feld wählen.");
        }
        if (form.operator() == null) {
            errors.add("Bitte eine Bedingung wählen.");
        }
        String pattern = form.pattern() == null ? "" : form.pattern().strip();
        if (pattern.isEmpty()) {
            errors.add("Bitte einen Suchtext eingeben.");
        } else if (pattern.length() > 500) {
            errors.add("Der Suchtext ist zu lang (höchstens 500 Zeichen).");
        } else if (form.field() != null && form.operator() != null) {
            try {
                new RuleMatcher(form.field(), form.operator(), pattern, form.direction());
            } catch (PatternSyntaxException e) {
                errors.add("Der reguläre Ausdruck ist ungültig: " + e.getDescription());
            }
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
        rule.setField(form.field());
        rule.setOperator(form.operator());
        rule.setPattern(pattern);
        rule.setDirection(form.direction() == null ? RuleDirection.ANY : form.direction());
        rule.setLedgerAccountNumber(number);
        rule.setEnabled(form.enabled());
        return rules.save(rule).getId();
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

    /**
     * Wendet die Import-Filter auf alle vorhandenen Umsätze ohne Sachkonto an.
     *
     * @return Anzahl der Umsätze, die dabei ein Sachkonto bekommen haben
     */
    public int applyToExisting() {
        int assigned = 0;
        for (Account account : accounts.findAll()) {
            List<BookingEntry> open = bookings.findByAccountIdAndLedgerAccountNumberIsNull(account.getId());
            filters.apply(open, new ImportFilterContext(account.getId(), ImportFilterContext.Trigger.REAPPLY));
            assigned += (int) open.stream().filter(b -> b.getLedgerAccountNumber() != null).count();
        }
        log.info("Import-Filter nachträglich angewendet: {} Umsätze mit Sachkonto.", assigned);
        return assigned;
    }

    private LedgerRule rule(long id) {
        return rules.findById(id).orElseThrow(() -> new NoSuchElementException("Regel nicht gefunden: " + id));
    }

    private static LedgerRuleView view(LedgerRule rule) {
        Account account = rule.getAccount();
        return new LedgerRuleView(rule.getId(), rule.getPosition(), rule.getName(),
                account == null ? null : account.getId(), account == null ? null : label(account),
                rule.getField(), rule.getOperator(), rule.getPattern(), rule.getDirection(),
                rule.getLedgerAccountNumber(), rule.isEnabled());
    }

    private static String label(Account account) {
        String name = account.getName() == null || account.getName().isBlank() ? account.getAccountType()
                : account.getName();
        return name == null || name.isBlank() ? Ibans.format(account.getIban())
                : name + " · " + Ibans.format(account.getIban());
    }
}
