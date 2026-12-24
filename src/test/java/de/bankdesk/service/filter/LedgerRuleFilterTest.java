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
        BookingEntry done = entry("Miete", "4210");
        done.setPurposeEdited(true);
        apply(done);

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

    /** Regel, die (auch) den Verwendungszweck setzt. */
    private static LedgerRule purposeRule(long id, String pattern, String number, String purpose) {
        LedgerRule rule = rule(RuleOperator.CONTAINS, pattern, number);
        rule.setId(id);
        rule.setPurpose(purpose);
        return rule;
    }

    @Test
    void regelSetztDenVerwendungszweckWieVonHand() {
        when(repository.findApplicable(7L)).thenReturn(List.of(purposeRule(1, "netflix", null, "Streaming-Abo")));
        BookingEntry abo = entry("NETFLIX.COM 123456", null);
        abo.setEndToEndRef("E2E-1");
        String fingerprint = "fp";
        abo.setFingerprint(fingerprint);

        assertThat(apply(abo)).isEqualTo(1);

        assertThat(abo.getDisplayPurpose()).isEqualTo("Streaming-Abo");
        assertThat(abo.isPurposeEdited()).isTrue();
        // Regel nur für den Zweck: kein Sachkonto; Original, SEPA-Angaben und Fingerprint bleiben
        assertThat(abo.getLedgerAccountNumber()).isNull();
        assertThat(abo.getPurpose()).isEqualTo("NETFLIX.COM 123456");
        assertThat(abo.getEndToEndRef()).isEqualTo("E2E-1");
        assertThat(abo.getFingerprint()).isEqualTo(fingerprint);
    }

    @Test
    void geaenderterVerwendungszweckBleibt() {
        when(repository.findApplicable(7L)).thenReturn(List.of(purposeRule(1, "netflix", "4900", "Streaming-Abo")));
        BookingEntry edited = entry("NETFLIX.COM 123456", null);
        edited.setDisplayPurpose("Eigener Text");
        edited.setPurposeEdited(true);

        assertThat(apply(edited)).isEqualTo(1);

        assertThat(edited.getDisplayPurpose()).isEqualTo("Eigener Text");
        assertThat(edited.getLedgerAccountNumber()).isEqualTo("4900");
    }

    @Test
    void sachkontoUndZweckAusVerschiedenenRegeln() {
        // erste Regel nur Zweck, zweite nur Sachkonto, dritte beides (kommt nicht mehr zum Zug)
        when(repository.findApplicable(7L)).thenReturn(List.of(
                purposeRule(1, "miete", null, "Miete Büro"),
                purposeRule(2, "miete", "4210", null),
                purposeRule(3, "miete", "4999", "Anderer Text")));
        BookingEntry rent = entry("Miete 12/2026", null);
        BookingEntry withLedger = entry("Miete 11/2026", "6310");

        assertThat(apply(rent, withLedger)).isEqualTo(2);

        assertThat(rent.getDisplayPurpose()).isEqualTo("Miete Büro");
        assertThat(rent.getLedgerAccountNumber()).isEqualTo("4210");
        // vorhandenes Sachkonto bleibt, der Zweck kommt trotzdem von der ersten Regel
        assertThat(withLedger.getLedgerAccountNumber()).isEqualTo("6310");
        assertThat(withLedger.getDisplayPurpose()).isEqualTo("Miete Büro");
    }

    @Test
    void neuerZweckWirktNichtAufAndereRegeln() {
        when(repository.findApplicable(7L)).thenReturn(List.of(
                purposeRule(1, "netflix", null, "Streaming"),
                purposeRule(2, "streaming", "4900", null)));
        BookingEntry abo = entry("NETFLIX.COM", null);

        apply(abo);

        assertThat(abo.getDisplayPurpose()).isEqualTo("Streaming");
        assertThat(abo.getLedgerAccountNumber()).isNull();
    }

    @Test
    void einzelneRegelUebernimmtNurWasSieGewinnt() {
        when(repository.findApplicable(7L)).thenReturn(List.of(
                purposeRule(1, "miete garage", "4220", null),
                purposeRule(2, "miete", "4210", "Miete")));
        BookingEntry garage = entry("Miete Garage", null);
        BookingEntry flat = entry("Miete Wohnung", null);

        int changed = filter.apply(List.of(new FilterableBooking(garage), new FilterableBooking(flat)), CONTEXT, 2L);

        assertThat(changed).isEqualTo(2);
        // Garage: das Sachkonto gewinnt Regel 1, also bleibt es leer; den Zweck gewinnt Regel 2
        assertThat(garage.getLedgerAccountNumber()).isNull();
        assertThat(garage.getDisplayPurpose()).isEqualTo("Miete");
        assertThat(flat.getLedgerAccountNumber()).isEqualTo("4210");
        assertThat(flat.getDisplayPurpose()).isEqualTo("Miete");
    }

    /** Regel mit Suchen und Ersetzen im Verwendungszweck. */
    private static LedgerRule replaceRule(long id, String condition, String search, String replacement) {
        LedgerRule rule = purposeRule(id, condition, null, replacement);
        rule.setPurposePattern(search);
        return rule;
    }

    @Test
    void suchenUndErsetzenSetztDenZweckWieVonHand() {
        when(repository.findApplicable(7L)).thenReturn(List.of(
                replaceRule(1, "festnetz", ".*RG (\\d+).*", "Mobilfunk ReNr $1")));
        BookingEntry bill = entry("Festnetz Vertragskonto 4725747165 RG 7395190172/09.12.2026", null);

        assertThat(apply(bill)).isEqualTo(1);

        assertThat(bill.getDisplayPurpose()).isEqualTo("Mobilfunk ReNr 7395190172");
        assertThat(bill.isPurposeEdited()).isTrue();
        assertThat(bill.getPurpose()).startsWith("Festnetz");
    }

    @Test
    void suchenUndErsetzenArbeitetAufDemAufbereitetenZweck() {
        when(repository.findApplicable(7L)).thenReturn(List.of(replaceRule(1, "rg", "RG (\\d+)", "ReNr $1")));
        BookingEntry bill = entry("SVWZ+RG 4711 EREF+X", null);
        bill.setDisplayPurpose("RG 4711");

        apply(bill);

        assertThat(bill.getDisplayPurpose()).isEqualTo("ReNr 4711");
    }

    @Test
    void ohneTrefferKommtDieNaechsteRegelMitZweck() {
        when(repository.findApplicable(7L)).thenReturn(List.of(
                replaceRule(1, "festnetz", "Kundennr (\\d+)", "Kunde $1"),
                purposeRule(2, "festnetz", "4920", "Telefon")));
        BookingEntry bill = entry("Festnetz RG 123", null);

        assertThat(apply(bill)).isEqualTo(1);

        assertThat(bill.getDisplayPurpose()).isEqualTo("Telefon");
        assertThat(bill.getLedgerAccountNumber()).isEqualTo("4920");
    }

    @Test
    void suchenUndErsetzenLaesstGeaendertenZweck() {
        when(repository.findApplicable(7L)).thenReturn(List.of(replaceRule(1, "festnetz", "RG", "ReNr")));
        BookingEntry edited = entry("Festnetz RG 123", null);
        edited.setDisplayPurpose("Festnetz RG 123 (geprüft)");
        edited.setPurposeEdited(true);

        assertThat(apply(edited)).isZero();

        assertThat(edited.getDisplayPurpose()).isEqualTo("Festnetz RG 123 (geprüft)");
    }

    @Test
    void suchenUndErsetzenNurFuerDieAngewendeteRegel() {
        when(repository.findApplicable(7L)).thenReturn(List.of(
                replaceRule(1, "festnetz", "RG (\\d+)", "ReNr $1"),
                purposeRule(2, "festnetz", null, "Telefon")));
        BookingEntry bill = entry("Festnetz RG 123", null);

        int changed = filter.apply(List.of(new FilterableBooking(bill)), CONTEXT, 2L);

        // Regel 1 trifft und gewinnt den Zweck, Regel 2 ändert deshalb nichts
        assertThat(changed).isZero();
        assertThat(bill.getDisplayPurpose()).isNull();
    }

    @Test
    void ungueltigeErsetzungLaesstDieRegelAus() {
        when(repository.findApplicable(7L)).thenReturn(List.of(
                replaceRule(1, "festnetz", "RG", "$3"),
                purposeRule(2, "festnetz", null, "Telefon")));
        BookingEntry bill = entry("Festnetz RG 123", null);

        apply(bill);

        assertThat(bill.getDisplayPurpose()).isEqualTo("Telefon");
    }
}
