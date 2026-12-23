package de.bankdesk.service.filter;

import de.bankdesk.domain.LedgerRule;
import de.bankdesk.domain.RuleCondition;
import de.bankdesk.repo.LedgerRuleRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;
import java.util.regex.PatternSyntaxException;

/**
 * Import-Filter „Sachkonten-Regeln“: ordnet Umsätzen ohne Sachkonto das Sachkonto der ersten passenden Regel zu
 * (Regeln nur für dieses Bankkonto vor allgemeinen, sonst nach Position). Vorhandene Zuordnungen, ob von Hand
 * oder aus dem CSV-Import, bleiben unverändert.
 */
@Slf4j
@Component
@Order(100)
public class LedgerRuleFilter implements ImportFilter {

    private final LedgerRuleRepository rules;

    public LedgerRuleFilter(LedgerRuleRepository rules) {
        this.rules = rules;
    }

    @Override
    public String id() {
        return "ledger-rules";
    }

    @Override
    public String name() {
        return "Sachkonten-Regeln";
    }

    @Override
    public int apply(List<FilterableBooking> bookings, ImportFilterContext context) {
        if (bookings.stream().allMatch(b -> b.ledgerAccountNumber() != null)) {
            return 0;
        }
        List<Compiled> compiled = compile(rules.findApplicable(context.accountId()));
        if (compiled.isEmpty()) {
            return 0;
        }
        int assigned = 0;
        for (FilterableBooking booking : bookings) {
            if (booking.ledgerAccountNumber() != null) {
                continue;
            }
            Compiled rule = compiled.stream().filter(r -> r.matches(booking)).findFirst().orElse(null);
            if (rule != null) {
                booking.setLedgerAccountNumber(rule.ledgerAccountNumber());
                assigned++;
            }
        }
        return assigned;
    }

    private static List<Compiled> compile(List<LedgerRule> rules) {
        List<Compiled> compiled = new ArrayList<>();
        for (LedgerRule rule : rules) {
            try {
                if (rule.getConditions().isEmpty()) {
                    continue; // nie gespeichert (mindestens eine Bedingung), zur Sicherheit
                }
                List<RuleMatcher> matchers = new ArrayList<>();
                for (RuleCondition condition : rule.getConditions()) {
                    matchers.add(new RuleMatcher(condition.field(), condition.operator(), condition.pattern(),
                            rule.getDirection()));
                }
                compiled.add(new Compiled(List.copyOf(matchers), rule.getLedgerAccountNumber()));
            } catch (PatternSyntaxException e) {
                // Wird beim Speichern geprüft; hier nur zur Sicherheit überspringen.
                log.warn("Sachkonten-Regel {} hat einen ungültigen regulären Ausdruck und wird übersprungen.",
                        rule.getId());
            }
        }
        return compiled;
    }

    /** Regel mit vorbereiteten Bedingungen: passt, wenn alle passen (jede prüft auch die Richtung). */
    private record Compiled(List<RuleMatcher> matchers, String ledgerAccountNumber) {

        boolean matches(FilterableBooking booking) {
            return matchers.stream().allMatch(m -> m.matches(booking));
        }
    }
}
