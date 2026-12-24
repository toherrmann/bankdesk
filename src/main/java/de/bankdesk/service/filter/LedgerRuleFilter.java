package de.bankdesk.service.filter;

import de.bankdesk.domain.LedgerRule;
import de.bankdesk.domain.RuleCondition;
import de.bankdesk.repo.LedgerRuleRepository;
import lombok.extern.slf4j.Slf4j;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.ArrayList;
import java.util.List;

/**
 * Import-Filter „Regeln“: setzt an Umsätzen Sachkonto und/oder Verwendungszweck nach der ersten passenden Regel
 * (Regeln nur für dieses Bankkonto vor allgemeinen, sonst nach Position), getrennt je Aktion: Das Sachkonto kommt von
 * der ersten passenden Regel mit Sachkonto, der Zweck von der ersten passenden mit Zweck. Vorhandene Sachkonten (von
 * Hand oder aus dem CSV-Import) und schon geänderte Verwendungszwecke (von Hand oder von einer Regel) bleiben.
 * Geprüft wird gegen den Stand vor dem Filter, ein neu gesetzter Zweck wirkt also nicht auf andere Regeln. Eine Regel
 * mit Suchen und Ersetzen ({@link PurposeReplacement}) zählt für den Zweck nur, wenn ihr Muster trifft und sich der
 * Zweck ändert; sonst kommt die nächste Regel mit Zweck dran.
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
        return "Regeln";
    }

    @Override
    public int apply(List<FilterableBooking> bookings, ImportFilterContext context) {
        return apply(bookings, context, null);
    }

    /**
     * Wie {@link #apply(List, ImportFilterContext)}; mit {@code onlyRuleId} übernimmt der Filter nur, was diese Regel
     * gewinnt (sie ist für Sachkonto bzw. Zweck die erste passende), damit die Reihenfolge der Regeln auch beim
     * Anwenden einer einzelnen Regel gilt.
     *
     * @return Anzahl der Umsätze, bei denen sich Sachkonto oder Verwendungszweck geändert hat
     */
    public int apply(List<FilterableBooking> bookings, ImportFilterContext context, Long onlyRuleId) {
        if (bookings.stream().allMatch(b -> b.ledgerAccountNumber() != null && b.purposeEdited())) {
            return 0;
        }
        List<Compiled> compiled = compile(rules.findApplicable(context.accountId()));
        if (compiled.isEmpty()) {
            return 0;
        }
        int changed = 0;
        for (FilterableBooking booking : bookings) {
            boolean needsLedger = booking.ledgerAccountNumber() == null;
            boolean needsPurpose = !booking.purposeEdited();
            if (!needsLedger && !needsPurpose) {
                continue;
            }
            Compiled ledgerRule = null;
            Compiled purposeRule = null;
            String newPurpose = null;
            for (Compiled rule : compiled) {
                boolean wantsLedger = needsLedger && ledgerRule == null && rule.ledgerAccountNumber() != null;
                boolean wantsPurpose = needsPurpose && purposeRule == null && rule.purpose() != null;
                if ((wantsLedger || wantsPurpose) && rule.matches(booking)) {
                    ledgerRule = wantsLedger ? rule : ledgerRule;
                    String purpose = wantsPurpose ? rule.newPurpose(booking) : null;
                    if (purpose != null) {
                        purposeRule = rule;
                        newPurpose = purpose;
                    }
                }
            }
            boolean bookingChanged = false;
            if (ledgerRule != null && ledgerRule.isOrAll(onlyRuleId)) {
                booking.setLedgerAccountNumber(ledgerRule.ledgerAccountNumber());
                bookingChanged = true;
            }
            if (purposeRule != null && purposeRule.isOrAll(onlyRuleId)) {
                booking.setEditedPurpose(newPurpose);
                bookingChanged = true;
            }
            if (bookingChanged) {
                changed++;
            }
        }
        return changed;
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
                PurposeAction purpose = purposeAction(rule);
                compiled.add(new Compiled(rule.getId(), List.copyOf(matchers), rule.getLedgerAccountNumber(), purpose));
            } catch (IllegalArgumentException e) { // auch PatternSyntaxException
                // Wird beim Speichern geprüft; hier nur zur Sicherheit überspringen.
                log.warn("Regel {} hat einen ungültigen regulären Ausdruck oder eine ungültige Ersetzung und wird übersprungen.", rule.getId());
            }
        }
        return compiled;
    }

    /** Zweck-Aktion der Regel: fester Text, Suchen und Ersetzen oder keine ({@code null}). */
    private static PurposeAction purposeAction(LedgerRule rule) {
        if (rule.getPurposePattern() != null && !rule.getPurposePattern().isBlank()) {
            PurposeReplacement replacement = PurposeReplacement.compile(rule.getPurposePattern(), rule.getPurpose());
            Long id = rule.getId();
            return booking -> {
                try {
                    return replacement.apply(booking.displayPurpose() != null ? booking.displayPurpose()
                            : booking.purpose());
                } catch (RuntimeException e) {
                    // unerwartet (Ersetzung wird beim Speichern geprüft); den Zweck selbst nicht loggen
                    log.warn("Regel {}: Suchen und Ersetzen im Verwendungszweck fehlgeschlagen ({}).", id,
                            e.getClass().getSimpleName());
                    return null;
                }
            };
        }
        if (rule.getPurpose() == null || rule.getPurpose().isBlank()) {
            return null;
        }
        String text = rule.getPurpose();
        return booking -> text;
    }

    /** Neuer Verwendungszweck für einen Umsatz; {@code null} = nichts zu tun. */
    @FunctionalInterface
    private interface PurposeAction {
        String newPurpose(FilterableBooking booking);
    }

    /** Regel mit vorbereiteten Bedingungen: passt, wenn alle passen (jede prüft auch die Richtung). */
    private record Compiled(Long id, List<RuleMatcher> matchers, String ledgerAccountNumber, PurposeAction purpose) {

        boolean matches(FilterableBooking booking) {
            return matchers.stream().allMatch(m -> m.matches(booking));
        }

        String newPurpose(FilterableBooking booking) {
            return purpose.newPurpose(booking);
        }

        /** Diese Regel ist gemeint ({@code onlyRuleId}) oder alle Regeln gelten ({@code null}). */
        boolean isOrAll(Long onlyRuleId) {
            return onlyRuleId == null || onlyRuleId.equals(id);
        }
    }
}
