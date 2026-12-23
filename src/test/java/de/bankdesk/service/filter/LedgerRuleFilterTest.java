package de.bankdesk.service.filter;

import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.LedgerRule;
import de.bankdesk.domain.RuleDirection;
import de.bankdesk.domain.RuleField;
import de.bankdesk.domain.RuleCondition;
import de.bankdesk.domain.RuleOperator;
import de.bankdesk.repo.LedgerRuleRepository;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

class LedgerRuleFilterTest {

    private static final ImportFilterContext CONTEXT = new ImportFilterContext(7L, ImportFilterContext.Trigger.BANK);

    private final LedgerRuleRepository repository = mock(LedgerRuleRepository.class);
    private final LedgerRuleFilter filter = new LedgerRuleFilter(repository);

    private static LedgerRule rule(RuleOperator operator, String pattern, String number) {
        LedgerRule rule = new LedgerRule();
        rule.getConditions().add(new de.bankdesk.domain.RuleCondition(RuleField.PURPOSE, operator, pattern));
        rule.setDirection(RuleDirection.ANY);
        rule.setLedgerAccountNumber(number);
        return rule;
    }

    private static BookingEntry entry(String purpose, String ledger) {
        BookingEntry entry = new BookingEntry();
        entry.setAmount(new BigDecimal("-10.00"));
        entry.setPurpose(purpose);
        entry.setLedgerAccountNumber(ledger);
        return entry;
    }

    private int apply(BookingEntry... entries) {
        return filter.apply(List.of(entries).stream().map(FilterableBooking::new).toList(), CONTEXT);
    }

    @Test
    void erstePassendeRegelGewinntUndVorhandenesSachkontoBleibt() {
        // Das Repository liefert schon in der richtigen Reihenfolge (Kontoregeln zuerst)
        when(repository.findApplicable(7L)).thenReturn(List.of(
                rule(RuleOperator.CONTAINS, "miete garage", "4220"),
                rule(RuleOperator.CONTAINS, "miete", "4210")));
        BookingEntry garage = entry("Miete Garage", null);
        BookingEntry flat = entry("Miete Wohnung", null);
        BookingEntry manual = entry("Miete Wohnung", "6310");
        BookingEntry other = entry("Strom", null);

        assertThat(apply(garage, flat, manual, other)).isEqualTo(2);

        assertThat(garage.getLedgerAccountNumber()).isEqualTo("4220");
        assertThat(flat.getLedgerAccountNumber()).isEqualTo("4210");
        assertThat(manual.getLedgerAccountNumber()).isEqualTo("6310");
        assertThat(other.getLedgerAccountNumber()).isNull();
    }

    @Test
    void ungueltigerRegulaererAusdruckWirdUebersprungen() {
        when(repository.findApplicable(7L)).thenReturn(List.of(
                rule(RuleOperator.REGEX, "(", "1"), rule(RuleOperator.CONTAINS, "strom", "4240")));
        BookingEntry power = entry("Strom", null);

        apply(power);

        assertThat(power.getLedgerAccountNumber()).isEqualTo("4240");
    }

    @Test
    void ohneOffeneUmsaetzeKeineAbfrage() {
        apply(entry("Miete", "4210"));

        verify(repository, never()).findApplicable(anyLong());
    }

    /** Regel mit mehreren Bedingungen (alle müssen passen). */
    private static LedgerRule ruleOf(RuleDirection direction, String number, RuleCondition... conditions) {
        LedgerRule rule = new LedgerRule();
        rule.getConditions().addAll(List.of(conditions));
        rule.setDirection(direction);
        rule.setLedgerAccountNumber(number);
        return rule;
    }

    private static BookingEntry entry(String counterparty, String purpose, String amount) {
        BookingEntry entry = entry(purpose, null);
        entry.setCounterparty(counterparty);
        entry.setAmount(new BigDecimal(amount));
        return entry;
    }

    @Test
    void mehrereBedingungenMuessenAllePassen() {
        when(repository.findApplicable(7L)).thenReturn(List.of(ruleOf(RuleDirection.ANY, "4240",
                new RuleCondition(RuleField.COUNTERPARTY, RuleOperator.CONTAINS, "stadtwerke"),
                new RuleCondition(RuleField.PURPOSE, RuleOperator.CONTAINS, "strom"))));
        BookingEntry power = entry("Stadtwerke Musterstadt", "Abschlag Strom 12/2026", "-80.00");
        BookingEntry water = entry("Stadtwerke Musterstadt", "Abschlag Wasser 12/2026", "-30.00");
        BookingEntry other = entry("Ökostrom GmbH", "Abschlag Strom", "-70.00");

        assertThat(apply(power, water, other)).isEqualTo(1);

        assertThat(power.getLedgerAccountNumber()).isEqualTo("4240");
        assertThat(water.getLedgerAccountNumber()).isNull();
        assertThat(other.getLedgerAccountNumber()).isNull();
    }

    @Test
    void richtungGiltZusaetzlichZuAllenBedingungen() {
        when(repository.findApplicable(7L)).thenReturn(List.of(ruleOf(RuleDirection.INCOMING, "8400",
                new RuleCondition(RuleField.COUNTERPARTY, RuleOperator.STARTS_WITH, "kunde"),
                new RuleCondition(RuleField.PURPOSE, RuleOperator.CONTAINS, "rechnung"))));
        BookingEntry income = entry("Kunde AG", "Rechnung 17", "500.00");
        BookingEntry refund = entry("Kunde AG", "Rechnung 17 Gutschrift", "-50.00");

        apply(income, refund);

        assertThat(income.getLedgerAccountNumber()).isEqualTo("8400");
        assertThat(refund.getLedgerAccountNumber()).isNull();
    }

    @Test
    void ungueltigerAusdruckInZweiterBedingungLaesstDieRegelAus() {
        when(repository.findApplicable(7L)).thenReturn(List.of(
                ruleOf(RuleDirection.ANY, "1",
                        new RuleCondition(RuleField.PURPOSE, RuleOperator.CONTAINS, "strom"),
                        new RuleCondition(RuleField.PURPOSE, RuleOperator.REGEX, "(")),
                rule(RuleOperator.CONTAINS, "strom", "4240")));
        BookingEntry power = entry("Strom", null);

        apply(power);

        assertThat(power.getLedgerAccountNumber()).isEqualTo("4240");
    }
}
