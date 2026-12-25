package de.bankdesk.service.filter;

import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.RuleDirection;
import de.bankdesk.domain.RuleField;
import de.bankdesk.domain.RuleOperator;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.regex.PatternSyntaxException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RuleMatcherTest {

    static FilterableBooking booking(String amount, String counterparty, String iban, String purpose) {
        BookingEntry entry = new BookingEntry();
        entry.setAmount(new BigDecimal(amount));
        entry.setCounterparty(counterparty);
        entry.setCounterpartyIban(iban);
        entry.setPurpose(purpose);
        return new FilterableBooking(entry);
    }

    private static boolean matches(RuleField field, RuleOperator operator, String pattern, FilterableBooking b) {
        return new RuleMatcher(field, operator, pattern, RuleDirection.ANY).matches(b);
    }

    private final FilterableBooking rent = booking("-950.00", "Hausverwaltung Muster GmbH",
            "DE40123456780000123456", "SVWZ+Miete\nDezember 2026 EREF+NOTPROVIDED");

    @Test
    void enthaeltOhneGrossKleinschreibungUndMitZeilenumbruchAlsLeerzeichen() {
        assertThat(matches(RuleField.PURPOSE, RuleOperator.CONTAINS, "MIETE dezember", rent)).isTrue();
        assertThat(matches(RuleField.PURPOSE, RuleOperator.CONTAINS, "Strom", rent)).isFalse();
    }

    @Test
    void beginntMitUndIstGleich() {
        assertThat(matches(RuleField.COUNTERPARTY, RuleOperator.STARTS_WITH, "hausverwaltung", rent)).isTrue();
        assertThat(matches(RuleField.COUNTERPARTY, RuleOperator.STARTS_WITH, "Muster", rent)).isFalse();
        assertThat(matches(RuleField.COUNTERPARTY, RuleOperator.EQUALS, " hausverwaltung  muster gmbh ", rent)).isTrue();
        assertThat(matches(RuleField.COUNTERPARTY, RuleOperator.EQUALS, "Hausverwaltung", rent)).isFalse();
    }

    @Test
    void ibanOhneLeerraumUndGrossKlein() {
        assertThat(matches(RuleField.COUNTERPARTY_IBAN, RuleOperator.EQUALS, "de40 1234 5678 0000 1234 56", rent)).isTrue();
        assertThat(matches(RuleField.COUNTERPARTY_IBAN, RuleOperator.STARTS_WITH, "DE40 1234", rent)).isTrue();
        assertThat(matches(RuleField.COUNTERPARTY_IBAN, RuleOperator.REGEX, "^DE40\\d+56$", rent)).isTrue();
    }

    @Test
    void gegenparteiOderZweck() {
        assertThat(matches(RuleField.ANY_TEXT, RuleOperator.CONTAINS, "gmbh", rent)).isTrue();
        assertThat(matches(RuleField.ANY_TEXT, RuleOperator.CONTAINS, "dezember", rent)).isTrue();
    }

    @Test
    void regulaererAusdruckOhneGrossKleinschreibung() {
        assertThat(matches(RuleField.PURPOSE, RuleOperator.REGEX, "miete\\s+dez", rent)).isTrue();
        assertThatThrownBy(() -> new RuleMatcher(RuleField.PURPOSE, RuleOperator.REGEX, "(", RuleDirection.ANY))
                .isInstanceOf(PatternSyntaxException.class);
    }

    @Test
    void richtung() {
        FilterableBooking salary = booking("3200.00", "Arbeitgeber", null, "Gehalt");
        RuleMatcher incoming = new RuleMatcher(RuleField.PURPOSE, RuleOperator.CONTAINS, "e", RuleDirection.INCOMING);
        RuleMatcher outgoing = new RuleMatcher(RuleField.PURPOSE, RuleOperator.CONTAINS, "e", RuleDirection.OUTGOING);

        assertThat(incoming.matches(salary)).isTrue();
        assertThat(incoming.matches(rent)).isFalse();
        assertThat(outgoing.matches(rent)).isTrue();
        assertThat(outgoing.matches(salary)).isFalse();
    }

    @Test
    void leeresFeldPasstNie() {
        FilterableBooking noIban = booking("-1.00", null, null, null);
        assertThat(matches(RuleField.COUNTERPARTY_IBAN, RuleOperator.REGEX, ".*", noIban)).isFalse();
        assertThat(matches(RuleField.ANY_TEXT, RuleOperator.CONTAINS, "x", noIban)).isFalse();
    }

    @Test
    void verwendungszweckPasstAuchUeberDenAufbereitetenText() {
        BookingEntry entry = new BookingEntry();
        entry.setAmount(new BigDecimal("-950.00"));
        entry.setCounterparty("Hausverwaltung");
        entry.setPurpose("SVWZ+Miete Dezem ber");
        entry.setDisplayPurpose("Miete Dezember");
        FilterableBooking booking = new FilterableBooking(entry);

        assertThat(matches(RuleField.PURPOSE, RuleOperator.CONTAINS, "dezember", booking)).isTrue();
        assertThat(matches(RuleField.PURPOSE, RuleOperator.EQUALS, "miete dezember", booking)).isTrue();
        assertThat(matches(RuleField.ANY_TEXT, RuleOperator.CONTAINS, "hausverwaltung miete dezember", booking)).isTrue();
        assertThat(matches(RuleField.PURPOSE, RuleOperator.CONTAINS, "SVWZ+", booking)).isTrue();
    }

    @Test
    void emailDerGegenpartei() {
        BookingEntry entry = new BookingEntry();
        entry.setAmount(new BigDecimal("-9.99"));
        entry.setCounterparty("示例商店");
        entry.setCounterpartyEmail("Billing@Musterdienst.example");
        FilterableBooking shop = new FilterableBooking(entry);

        assertThat(matches(RuleField.COUNTERPARTY_EMAIL, RuleOperator.CONTAINS, "musterdienst", shop)).isTrue();
        assertThat(matches(RuleField.COUNTERPARTY_EMAIL, RuleOperator.CONTAINS, "musterdienst", rent)).isFalse();
        assertThat(matches(RuleField.COUNTERPARTY, RuleOperator.CONTAINS, "musterdienst", shop)).isFalse();
    }
}
