package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.RuleCondition;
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
import java.util.List;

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

    @Test
    void legtAnAmEndeUndLiefertLesemodell() {
        long first = service.save(null, new LedgerRuleForm(" Miete ", null, RuleField.PURPOSE, RuleOperator.CONTAINS,
                " Miete ", null, " 4210 ", true));
        long second = service.save(null, form(giro.getId(), "Strom", "4240"));

        assertThat(service.rules()).extracting(LedgerRuleView::id).containsExactly(first, second);
        LedgerRuleView view = service.rules().getFirst();
        assertThat(view.name()).isEqualTo("Miete");
        assertThat(view.conditions().getFirst().pattern()).isEqualTo("Miete");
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
                        .containsExactly("Bitte einen Suchtext eingeben.",
                                "Bitte ein Sachkonto oder einen Verwendungszweck angeben."));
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
        assertThat(changed.conditions().getFirst().field()).isEqualTo(RuleField.COUNTERPARTY);
        assertThat(changed.enabled()).isFalse();
        assertThat(changed.position()).isEqualTo(3);

        service.delete(a);
        assertThat(service.rules()).extracting(LedgerRuleView::id).containsExactly(c, b);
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

        assertThat(repository.findAll()).singleElement().satisfies(r -> assertThat(r.getConditions().getFirst().pattern()).isEqualTo("a"));
    }

    private static LedgerRuleForm form(String number, RuleCondition... conditions) {
        return new LedgerRuleForm(null, null, List.of(conditions), RuleDirection.ANY, number, true);
    }

    @Test
    void mehrereBedingungenInIhrerReihenfolgeSpeichernUndAendern() {
        RuleCondition counterparty = new RuleCondition(RuleField.COUNTERPARTY, RuleOperator.CONTAINS, " Stadtwerke ");
        RuleCondition purpose = new RuleCondition(RuleField.PURPOSE, RuleOperator.CONTAINS, "Strom");
        long id = service.save(null, form("4240", counterparty, purpose));
        em.flush();
        em.clear();

        assertThat(service.rules().getFirst().conditions()).containsExactly(
                new RuleCondition(RuleField.COUNTERPARTY, RuleOperator.CONTAINS, "Stadtwerke"), purpose);

        RuleCondition iban = new RuleCondition(RuleField.COUNTERPARTY_IBAN, RuleOperator.EQUALS, "DE02120300000000202051");
        service.save(id, form("4240", purpose, iban));
        em.flush();
        em.clear();
        assertThat(service.rules().getFirst().conditions()).containsExactly(purpose, iban);

        service.save(id, form("4240", iban));
        em.flush();
        em.clear();
        assertThat(service.rules().getFirst().conditions()).containsExactly(iban);
    }

    @Test
    void fehlerNennenDieBedingung() {
        RuleCondition ok = new RuleCondition(RuleField.PURPOSE, RuleOperator.CONTAINS, "Strom");

        assertThatThrownBy(() -> service.save(null, form("4240", ok,
                new RuleCondition(RuleField.PURPOSE, RuleOperator.CONTAINS, " "),
                new RuleCondition(RuleField.PURPOSE, RuleOperator.REGEX, "("))))
                .isInstanceOf(ValidationException.class)
                .satisfies(e -> assertThat(((ValidationException) e).errors()).containsExactly(
                        "Bedingung 2: Bitte einen Suchtext eingeben.",
                        "Bedingung 3: Der reguläre Ausdruck ist ungültig: Unclosed group"));
        assertThat(repository.count()).isZero();
    }

    @Test
    void ohneBedingungIstEinFehler() {
        assertThatThrownBy(() -> service.save(null, form("4240")))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("mindestens eine Bedingung");
    }

    @Test
    void loeschenEntferntAuchDieBedingungen() {
        long id = service.save(null, form("4240",
                new RuleCondition(RuleField.COUNTERPARTY, RuleOperator.CONTAINS, "Stadtwerke"),
                new RuleCondition(RuleField.PURPOSE, RuleOperator.CONTAINS, "Strom")));
        em.flush();
        em.clear();

        service.delete(id);
        em.flush();

        Number left = (Number) em.getEntityManager()
                .createNativeQuery("select count(*) from ledger_rule_condition").getSingleResult();
        assertThat(left.longValue()).isZero();
    }

    private static LedgerRuleForm purposeForm(Long accountId, String pattern, String number, String purpose) {
        return new LedgerRuleForm(null, accountId, List.of(new RuleCondition(RuleField.PURPOSE, RuleOperator.CONTAINS,
                pattern)), RuleDirection.ANY, number, true, purpose);
    }

    private BookingEntry booking(Account account, String purpose, String fingerprint) {
        BookingEntry entry = TestData.booking(account, LocalDate.of(2026, 12, 1), "-10.00", fingerprint);
        entry.setPurpose(purpose);
        return em.persist(entry);
    }

    @Test
    void zweckSpeichernSachkontoOptional() {
        long id = service.save(null, purposeForm(null, "netflix", " ", "  Streaming-Abo "));

        LedgerRuleView view = service.rules().getFirst();
        assertThat(view.id()).isEqualTo(id);
        assertThat(view.purpose()).isEqualTo("Streaming-Abo");
        assertThat(view.ledgerAccountNumber()).isNull();
        assertThat(view.toForm().purpose()).isEqualTo("Streaming-Abo");

        service.save(id, purposeForm(null, "netflix", "4900", " "));
        assertThat(service.rules().getFirst().purpose()).isNull();
        assertThat(service.rules().getFirst().ledgerAccountNumber()).isEqualTo("4900");
    }

    @Test
    void zweckZuLang() {
        assertThatThrownBy(() -> service.save(null, purposeForm(null, "x", null, "a".repeat(2001))))
                .isInstanceOfSatisfying(ValidationException.class, e -> assertThat(e.errors())
                        .containsExactly("Der Verwendungszweck ist zu lang (höchstens 2000 Zeichen)."));
    }

    @Test
    void anwendenNurDieseRegelUndNurIhrKonto() {
        BookingEntry giroRent = booking(giro, "Miete Dezember", "g1");
        BookingEntry savingsRent = booking(savings, "Miete Dezember", "s1");
        BookingEntry giroOther = booking(giro, "Strom", "g2");
        service.save(null, purposeForm(null, "strom", "4240", null)); // andere Regel: bleibt unangewendet
        long rent = service.save(null, purposeForm(giro.getId(), "miete", "4210", "Miete Büro"));

        assertThat(service.apply(rent)).isEqualTo(1);
        em.flush();
        em.clear();

        BookingEntry giroAfter = em.find(BookingEntry.class, giroRent.getId());
        assertThat(giroAfter.getLedgerAccountNumber()).isEqualTo("4210");
        assertThat(giroAfter.getDisplayPurpose()).isEqualTo("Miete Büro");
        assertThat(giroAfter.isPurposeEdited()).isTrue();
        assertThat(em.find(BookingEntry.class, savingsRent.getId()).getLedgerAccountNumber()).isNull();
        assertThat(em.find(BookingEntry.class, giroOther.getId()).getLedgerAccountNumber()).isNull();

        // erneut: nichts mehr zu tun
        assertThat(service.apply(rent)).isZero();
    }

    @Test
    void deaktivierteRegelAendertNichts() {
        BookingEntry entry = booking(giro, "Miete", "g1");
        long id = service.save(null, new LedgerRuleForm(null, null, List.of(new RuleCondition(RuleField.PURPOSE,
                RuleOperator.CONTAINS, "miete")), RuleDirection.ANY, "4210", false, null));

        assertThat(service.apply(id)).isZero();
        assertThat(entry.getLedgerAccountNumber()).isNull();
    }
}
