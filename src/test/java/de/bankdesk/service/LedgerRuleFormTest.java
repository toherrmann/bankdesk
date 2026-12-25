package de.bankdesk.service;

import de.bankdesk.domain.BookingSource;
import de.bankdesk.domain.RuleDirection;
import de.bankdesk.domain.RuleField;
import de.bankdesk.domain.RuleOperator;
import de.bankdesk.service.filter.SepaPurpose;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;

import static org.assertj.core.api.Assertions.assertThat;

class LedgerRuleFormTest {

    private static final LocalDate DAY = LocalDate.of(2026, 11, 3);

    private static BookingRow booking(String counterparty, String iban, String purpose, SepaPurpose details,
                                      String ledger) {
        return new BookingRow(1, DAY, DAY, new BigDecimal("-950.00"), "EUR", counterparty, iban, purpose, null, null,
                ledger, null, BookingSource.BANK, false, details);
    }

    @Test
    void gegenparteiEnthaeltMitBankkontoUndSachkonto() {
        LedgerRuleForm form = LedgerRuleForm.fromBooking(
                booking("  Hausverwaltung Schmidt ", "DE89370400440532013000", "Miete", null, "4210"), 7L);

        assertThat(form).isEqualTo(new LedgerRuleForm(null, 7L, RuleField.COUNTERPARTY, RuleOperator.CONTAINS,
                "Hausverwaltung Schmidt", RuleDirection.ANY, "4210", true));
    }

    @Test
    void ohneGegenparteiDerAufbereiteteVerwendungszweck() {
        SepaPurpose details = new SepaPurpose("Beitrag Fitnessstudio", "E2E-1", null, null, null, null, null);

        LedgerRuleForm form = LedgerRuleForm.fromBooking(
                booking(" ", null, "EREF+E2E-1 SVWZ+Beitrag Fitnessstudio", details, null), 7L);

        assertThat(form.conditions().getFirst().field()).isEqualTo(RuleField.PURPOSE);
        assertThat(form.conditions().getFirst().pattern()).isEqualTo("Beitrag Fitnessstudio");
        assertThat(form.ledgerAccountNumber()).isNull();
    }

    @Test
    void ohneGegenparteiUndZweckDieIban() {
        LedgerRuleForm form = LedgerRuleForm.fromBooking(booking(null, "DE89370400440532013000", "", null, null), 7L);

        assertThat(form.conditions().getFirst().field()).isEqualTo(RuleField.COUNTERPARTY_IBAN);
        assertThat(form.conditions().getFirst().pattern()).isEqualTo("DE89370400440532013000");
    }

    @Test
    void ganzOhneTextLeeresSuchfeld() {
        LedgerRuleForm form = LedgerRuleForm.fromBooking(booking(null, null, null, null, null), 7L);

        assertThat(form.conditions().getFirst().field()).isEqualTo(RuleField.COUNTERPARTY);
        assertThat(form.conditions().getFirst().pattern()).isEmpty();
        assertThat(form.accountId()).isEqualTo(7L);
    }

    @Test
    void mitEmailDerGegenparteiDieEmail() {
        BookingRow row = new BookingRow(1, DAY, DAY, new BigDecimal("-9.99"), "USD", "示例商店", null, null, null,
                null, null, null, BookingSource.BANK, false, null, null, " billing@musterdienst.example ");

        LedgerRuleForm form = LedgerRuleForm.fromBooking(row, 7L);

        assertThat(form).isEqualTo(new LedgerRuleForm(null, 7L, RuleField.COUNTERPARTY_EMAIL, RuleOperator.CONTAINS,
                "billing@musterdienst.example", RuleDirection.ANY, null, true));
    }
}
