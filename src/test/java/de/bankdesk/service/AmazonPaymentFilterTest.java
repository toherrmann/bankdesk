package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.bank.amazon.AmazonOrderData;
import de.bankdesk.domain.AccessType;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.RuleCondition;
import de.bankdesk.domain.RuleDirection;
import de.bankdesk.domain.RuleField;
import de.bankdesk.domain.RuleOperator;
import de.bankdesk.service.filter.AmazonOrderFilter;
import de.bankdesk.service.filter.AmazonPaymentFilter;
import de.bankdesk.service.filter.ImportFilterChain;
import de.bankdesk.service.filter.LedgerRuleFilter;
import de.bankdesk.service.filter.PurposeCleanupFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static de.bankdesk.TestData.IBAN_GIRO;
import static org.assertj.core.api.Assertions.assertThat;

/** Feature 29b/30: Artikel bekannter Amazon-Bestellungen bei Umsätzen anderer Konten (erfundene Daten). */
@DataJpaTest
@Import({ImportFilterService.class, LedgerRuleService.class, ImportFilterChain.class, PurposeCleanupFilter.class,
        AmazonOrderFilter.class, AmazonPaymentFilter.class, LedgerRuleFilter.class, AmazonOrderStore.class,
        AmazonPaymentMatcher.class, AmazonOrderQueryService.class, FixedClockConfig.class})
class AmazonPaymentFilterTest {

    private static final String ORDER = "302-1234567-1234567";

    @Autowired private TestEntityManager em;
    @Autowired private ImportFilterService filters;
    @Autowired private LedgerRuleService rules;
    @Autowired private AmazonOrderStore orders;
    @Autowired private AmazonOrderQueryService queries;

    private BankAccess amazon;
    private Account giro;

    @BeforeEach
    void setUp() {
        amazon = TestData.access("Amazon");
        amazon.setAccessType(AccessType.AMAZON);
        amazon.setBankCode(null);
        amazon.setUserId(null);
        amazon.setFintsUrl(null);
        amazon = em.persist(amazon);
        BankAccess bank = em.persist(TestData.access("Testbank"));
        giro = em.persist(TestData.account(bank, IBAN_GIRO, "Giro"));
        em.flush();
    }

    private void storeOrder() {
        orders.store(amazon, List.of(new AmazonOrderData(ORDER, LocalDate.of(2026, 11, 2), new BigDecimal("41.98"),
                "EUR", "Zugestellt", List.of(new AmazonOrderData.Item("USB-C-Ladekabel", 2),
                new AmazonOrderData.Item("Bürolampe LED", 1)))));
        em.flush();
    }

    private BookingEntry booking(String purpose, String amount) {
        BookingEntry entry = TestData.booking(giro, LocalDate.of(2026, 11, 3), amount,
                Integer.toHexString((purpose + amount).hashCode()));
        entry.setCounterparty("AMAZON PAYMENTS EUROPE S.C.A.");
        entry.setPurpose(purpose);
        return em.persist(entry);
    }

    private BookingEntry reload(BookingEntry entry) {
        em.flush();
        em.clear();
        return em.find(BookingEntry.class, entry.getId());
    }

    @Test
    void artikelVorDemZweckUndBeimZweitenLaufKeineAenderung() {
        storeOrder();
        BookingEntry debit = booking("EREF+" + ORDER + " SVWZ+" + ORDER + " AMZN Mktp DE", "-41.98");
        BookingEntry unknown = booking("SVWZ+999-0000000-0000000 AMZN Mktp DE", "-5.00");
        em.flush();

        Map<String, Integer> first = filters.applyToExisting();

        assertThat(reload(debit).getDisplayPurpose())
                .isEqualTo("2× USB-C-Ladekabel; Bürolampe LED · " + ORDER + " AMZN Mktp DE");
        assertThat(reload(debit).isPurposeEdited()).isFalse();
        assertThat(reload(unknown).getDisplayPurpose()).isEqualTo("999-0000000-0000000 AMZN Mktp DE");
        assertThat(first).containsEntry("Amazon-Artikel bei Zahlungen", 1);
        assertThat(filters.applyToExisting().values()).allMatch(count -> count == 0);
    }

    @Test
    void erstattungUndBearbeiteterZweck() {
        storeOrder();
        BookingEntry refund = booking(ORDER + " Amazon.de Erstattung", "12.00");
        BookingEntry edited = booking(ORDER + " AMZN Mktp DE", "-41.98");
        edited.setDisplayPurpose("Geschenk für Max");
        edited.setPurposeEdited(true);
        em.flush();

        filters.applyToExisting();

        assertThat(reload(refund).getDisplayPurpose()).startsWith("Erstattung: 2× USB-C-Ladekabel");
        assertThat(reload(edited).getDisplayPurpose()).isEqualTo("Geschenk für Max");
    }

    @Test
    void regelGreiftAufDieArtikel() {
        storeOrder();
        rules.save(null, new LedgerRuleForm(null, null, List.of(new RuleCondition(RuleField.PURPOSE,
                RuleOperator.CONTAINS, "ladekabel")), RuleDirection.ANY, "4930", true, null));
        BookingEntry debit = booking(ORDER + " AMZN Mktp DE", "-41.98");
        em.flush();

        filters.applyToExisting();

        assertThat(reload(debit).getLedgerAccountNumber()).isEqualTo("4930");
    }

    @Test
    void bestellungKommtNachDemBankumsatz() {
        BookingEntry debit = booking(ORDER + " AMZN Mktp DE", "-41.98");
        filters.applyToExisting();
        assertThat(reload(debit).getDisplayPurpose()).isEqualTo(ORDER + " AMZN Mktp DE");

        storeOrder(); // wie nach dem Amazon-Abruf

        assertThat(reload(debit).getDisplayPurpose()).startsWith("2× USB-C-Ladekabel; Bürolampe LED · ");
    }

    @Test
    void bestellungImDetaildialog() {
        storeOrder();
        BookingEntry debit = booking(ORDER + " AMZN Mktp DE", "-41.98");
        BookingEntry other = booking("Miete", "-500.00");
        em.flush();

        List<AmazonOrderQueryService.AmazonOrderView> views = queries.ordersFor(debit.getId());

        assertThat(views).singleElement().satisfies(view -> {
            assertThat(view.orderId()).isEqualTo(ORDER);
            assertThat(view.articles()).containsExactly("2× USB-C-Ladekabel", "Bürolampe LED");
        });
        assertThat(queries.ordersFor(other.getId())).isEmpty();
        assertThat(queries.ordersFor(0)).isEmpty();
    }
}
