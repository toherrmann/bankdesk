package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.RuleDirection;
import de.bankdesk.domain.RuleField;
import de.bankdesk.domain.RuleOperator;
import de.bankdesk.service.filter.ImportFilterChain;
import de.bankdesk.service.filter.LedgerRuleFilter;
import de.bankdesk.service.filter.PurposeCleanupFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;

import java.time.LocalDate;
import java.util.Map;

import static de.bankdesk.TestData.IBAN_GIRO;
import static de.bankdesk.TestData.IBAN_TAGESGELD;
import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@Import({ImportFilterService.class, LedgerRuleService.class, ImportFilterChain.class, LedgerRuleFilter.class,
        PurposeCleanupFilter.class})
class ImportFilterServiceTest {

    @Autowired private TestEntityManager em;
    @Autowired private ImportFilterService service;
    @Autowired private LedgerRuleService rules;

    private Account giro;
    private Account savings;

    @BeforeEach
    void setUp() {
        BankAccess access = em.persist(TestData.access("Testbank"));
        giro = em.persist(TestData.account(access, IBAN_GIRO, "Giro"));
        savings = em.persist(TestData.account(access, IBAN_TAGESGELD, "Tagesgeld"));
        em.flush();
    }

    private static LedgerRuleForm form(Long accountId, String pattern, String number, boolean enabled) {
        return new LedgerRuleForm(null, accountId, RuleField.PURPOSE, RuleOperator.CONTAINS, pattern, RuleDirection.ANY,
                number, enabled);
    }

    private BookingEntry booking(Account account, String purpose, String ledger) {
        BookingEntry entry = TestData.booking(account, LocalDate.of(2026, 11, 3), "-10.00", purpose + ledger);
        entry.setPurpose(purpose);
        entry.setLedgerAccountNumber(ledger);
        return em.persist(entry);
    }

    @Test
    void wendetAlleFilterAnKontoregelVorAllgemeinerUndZaehltJeFilter() {
        rules.save(null, form(null, "miete", "4210", true));
        rules.save(null, form(giro.getId(), "miete", "4220", true));
        rules.save(null, form(null, "strom", "4240", false));
        BookingEntry giroRent = booking(giro, "EREF+NOTPROVIDED SVWZ+Miete", null);
        BookingEntry savingsRent = booking(savings, "Miete", null);
        BookingEntry manual = booking(giro, "Miete", "6310");
        BookingEntry power = booking(giro, "Strom", null);
        em.flush();

        Map<String, Integer> changed = service.applyToExisting();
        em.flush();
        em.clear();

        // je Umsatz einmal gezählt, beim letzten Filter, der ihn geändert hat
        assertThat(changed).containsExactly(Map.entry("Verwendungszweck aufbereiten", 2),
                Map.entry("Regeln", 2));
        BookingEntry stored = em.find(BookingEntry.class, giroRent.getId());
        assertThat(stored.getLedgerAccountNumber()).isEqualTo("4220");
        assertThat(stored.getDisplayPurpose()).isEqualTo("Miete");
        assertThat(em.find(BookingEntry.class, savingsRent.getId()).getLedgerAccountNumber()).isEqualTo("4210");
        assertThat(em.find(BookingEntry.class, manual.getId()).getLedgerAccountNumber()).isEqualTo("6310");
        assertThat(em.find(BookingEntry.class, power.getId()).getLedgerAccountNumber()).isNull();

        assertThat(service.applyToExisting()).containsExactly(Map.entry("Verwendungszweck aufbereiten", 0),
                Map.entry("Regeln", 0));
    }

    @Test
    void regelZweckBleibtBeimErneutenAufbereiten() {
        rules.save(null, new de.bankdesk.service.LedgerRuleForm(null, null, java.util.List.of(
                new de.bankdesk.domain.RuleCondition(de.bankdesk.domain.RuleField.PURPOSE,
                        de.bankdesk.domain.RuleOperator.CONTAINS, "netflix")),
                de.bankdesk.domain.RuleDirection.ANY, null, true, "Streaming-Abo"));
        BookingEntry abo = booking(giro, "EREF+NOTPROVIDED SVWZ+NETFLIX.COM 4711", null);
        em.flush();

        assertThat(service.applyToExisting()).containsExactly(Map.entry("Verwendungszweck aufbereiten", 0),
                Map.entry("Regeln", 1));
        // zweiter Lauf: „Verwendungszweck aufbereiten“ lässt den von der Regel gesetzten Zweck stehen
        assertThat(service.applyToExisting()).containsExactly(Map.entry("Verwendungszweck aufbereiten", 0),
                Map.entry("Regeln", 0));
        em.flush();
        em.clear();

        BookingEntry stored = em.find(BookingEntry.class, abo.getId());
        assertThat(stored.getDisplayPurpose()).isEqualTo("Streaming-Abo");
        assertThat(stored.isPurposeEdited()).isTrue();
        assertThat(stored.getPurpose()).isEqualTo("EREF+NOTPROVIDED SVWZ+NETFLIX.COM 4711");
    }
}
