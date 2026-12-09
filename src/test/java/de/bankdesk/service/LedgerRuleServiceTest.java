package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.ChartOfAccounts;
import de.bankdesk.domain.LedgerAccount;
import de.bankdesk.domain.RuleDirection;
import de.bankdesk.domain.RuleField;
import de.bankdesk.domain.RuleOperator;
import de.bankdesk.repo.BankAccessRepository;
import de.bankdesk.repo.LedgerRuleRepository;
import de.bankdesk.service.filter.ImportFilterChain;
import de.bankdesk.service.filter.LedgerRuleFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;

import java.time.LocalDate;

import static de.bankdesk.TestData.IBAN_GIRO;
import static de.bankdesk.TestData.IBAN_TAGESGELD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Import({LedgerRuleService.class, ImportFilterChain.class, LedgerRuleFilter.class})
class LedgerRuleServiceTest {

    @Autowired private TestEntityManager em;
    @Autowired private LedgerRuleService service;
    @Autowired private LedgerRuleRepository repository;
    @Autowired private BankAccessRepository accessRepository;

    private BankAccess access;
    private Account giro;
    private Account savings;

    @BeforeEach
    void setUp() {
        access = em.persist(TestData.access("Testbank"));
        giro = em.persist(TestData.account(access, IBAN_GIRO, "Giro"));
        savings = em.persist(TestData.account(access, IBAN_TAGESGELD, "Tagesgeld"));
        em.flush();
    }

    private static LedgerRuleForm form(Long accountId, String pattern, String number) {
        return new LedgerRuleForm(null, accountId, RuleField.PURPOSE, RuleOperator.CONTAINS, pattern, RuleDirection.ANY,
                number, true);
    }

    private BookingEntry booking(Account account, String purpose, String ledger) {
        BookingEntry entry = TestData.booking(account, LocalDate.of(2026, 11, 3), "-10.00", purpose + ledger);
        entry.setPurpose(purpose);
        entry.setLedgerAccountNumber(ledger);
        return em.persist(entry);
    }

    @Test
    void legtAnAmEndeUndLiefertLesemodell() {
        long first = service.save(null, new LedgerRuleForm(" Miete ", null, RuleField.PURPOSE, RuleOperator.CONTAINS,
                " Miete ", null, " 4210 ", true));
        long second = service.save(null, form(giro.getId(), "Strom", "4240"));

        assertThat(service.rules()).extracting(LedgerRuleView::id).containsExactly(first, second);
        LedgerRuleView view = service.rules().getFirst();
        assertThat(view.name()).isEqualTo("Miete");
        assertThat(view.pattern()).isEqualTo("Miete");
        assertThat(view.direction()).isEqualTo(RuleDirection.ANY);
        assertThat(view.ledgerAccountNumber()).isEqualTo("4210");
        assertThat(view.accountId()).isNull();
        assertThat(service.rules().get(1).accountLabel()).isEqualTo("Giro · DE40 1234 5678 0000 1234 56");
    }

    @Test
    void prueftEingaben() {
        assertThatThrownBy(() -> service.save(null, new LedgerRuleForm(null, null, RuleField.PURPOSE,
                RuleOperator.REGEX, "(", RuleDirection.ANY, "42x", true)))
                .isInstanceOfSatisfying(ValidationException.class, e -> assertThat(e.errors()).hasSize(2)
                        .anySatisfy(m -> assertThat(m).startsWith("Der reguläre Ausdruck ist ungültig"))
                        .anySatisfy(m -> assertThat(m).contains("nur aus Ziffern")));
        assertThatThrownBy(() -> service.save(null, form(null, " ", null)))
                .isInstanceOfSatisfying(ValidationException.class, e -> assertThat(e.errors())
                        .containsExactly("Bitte einen Suchtext eingeben.", "Bitte ein Sachkonto eingeben."));
    }

    @Test
    void aendertUndVerschiebtUndLoescht() {
        long a = service.save(null, form(null, "a", "1"));
        long b = service.save(null, form(null, "b", "2"));
        long c = service.save(null, form(null, "c", "3"));

        service.move(c, -1);
        assertThat(service.rules()).extracting(LedgerRuleView::id).containsExactly(a, c, b);
        service.move(a, -1);
        assertThat(service.rules()).extracting(LedgerRuleView::id).containsExactly(a, c, b);

        service.save(b, new LedgerRuleForm("Neu", null, RuleField.COUNTERPARTY, RuleOperator.EQUALS, "x",
                RuleDirection.OUTGOING, "9", false));
        LedgerRuleView changed = service.rules().getLast();
        assertThat(changed.field()).isEqualTo(RuleField.COUNTERPARTY);
        assertThat(changed.enabled()).isFalse();
        assertThat(changed.position()).isEqualTo(3);

        service.delete(a);
        assertThat(service.rules()).extracting(LedgerRuleView::id).containsExactly(c, b);
    }

    @Test
    void nachtraeglichAnwendenKontoregelVorAllgemeinerRegel() {
        service.save(null, form(null, "miete", "4210"));
        service.save(null, form(giro.getId(), "miete", "4220"));
        service.save(null, new LedgerRuleForm(null, null, RuleField.PURPOSE, RuleOperator.CONTAINS, "strom",
                RuleDirection.ANY, "4240", false));
        BookingEntry giroRent = booking(giro, "Miete", null);
        BookingEntry savingsRent = booking(savings, "Miete", null);
        BookingEntry manual = booking(giro, "Miete", "6310");
        BookingEntry power = booking(giro, "Strom", null);
        em.flush();

        int assigned = service.applyToExisting();
        em.flush();
        em.clear();

        assertThat(assigned).isEqualTo(2);
        assertThat(em.find(BookingEntry.class, giroRent.getId()).getLedgerAccountNumber()).isEqualTo("4220");
        assertThat(em.find(BookingEntry.class, savingsRent.getId()).getLedgerAccountNumber()).isEqualTo("4210");
        assertThat(em.find(BookingEntry.class, manual.getId()).getLedgerAccountNumber()).isEqualTo("6310");
        assertThat(em.find(BookingEntry.class, power.getId()).getLedgerAccountNumber()).isNull();
    }

    @Test
    void loeschenDesZugangsEntferntKontoregeln() {
        service.save(null, form(null, "a", "1"));
        service.save(null, form(giro.getId(), "b", "2"));
        em.flush();
        em.clear();

        accessRepository.deleteWithDependentsById(access.getId());
        em.flush();
        em.clear();

        assertThat(repository.findAll()).singleElement().satisfies(r -> assertThat(r.getPattern()).isEqualTo("a"));
    }

    @Test
    void bezeichnungDesSachkontosAusDemPlanOderAllenPlaenen() {
        ChartOfAccounts skr03 = em.persist(new ChartOfAccounts("SKR03"));
        ChartOfAccounts skr04 = em.persist(new ChartOfAccounts("SKR04"));
        em.persist(new LedgerAccount(skr03, "4210", "Miete"));
        em.persist(new LedgerAccount(skr04, "4210", "Grundstücksaufwendungen"));
        em.flush();

        assertThat(service.ledgerAccountName(skr03.getId(), " 4210 ")).contains("Miete");
        assertThat(service.ledgerAccountName(skr03.getId(), "421")).isEmpty();
        assertThat(service.ledgerAccountName(null, "4210"))
                .contains("Miete (SKR03) · Grundstücksaufwendungen (SKR04)");
        assertThat(service.ledgerAccountName(null, "42a")).isEmpty();
        assertThat(service.ledgerAccountName(null, "")).isEmpty();
    }
}
