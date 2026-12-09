package de.bankdesk.service.filter;

import de.bankdesk.domain.LedgerRule;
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
    public void apply(List<FilterableBooking> bookings, ImportFilterContext context) {
        if (bookings.stream().allMatch(b -> b.ledgerAccountNumber() != null)) {
            return;
        }
        List<Compiled> compiled = compile(rules.findApplicable(context.accountId()));
        if (compiled.isEmpty()) {
            return;
        }
        for (FilterableBooking booking : bookings) {
            if (booking.ledgerAccountNumber() != null) {
                continue;
            }
            compiled.stream().filter(rule -> rule.matcher().matches(booking)).findFirst()
                    .ifPresent(rule -> booking.setLedgerAccountNumber(rule.ledgerAccountNumber()));
        }
    }

    private static List<Compiled> compile(List<LedgerRule> rules) {
        List<Compiled> compiled = new ArrayList<>();
        for (LedgerRule rule : rules) {
            try {
                compiled.add(new Compiled(new RuleMatcher(rule.getField(), rule.getOperator(), rule.getPattern(),
                        rule.getDirection()), rule.getLedgerAccountNumber()));
            } catch (PatternSyntaxException e) {
                // Wird beim Speichern geprüft; hier nur zur Sicherheit überspringen.
                log.warn("Sachkonten-Regel {} hat einen ungültigen regulären Ausdruck und wird übersprungen.",
                        rule.getId());
            }
        }
        return compiled;
    }

    private record Compiled(RuleMatcher matcher, String ledgerAccountNumber) {
    }
}
