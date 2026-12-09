package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.ChartOfAccounts;
import de.bankdesk.domain.LedgerAccount;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;

import java.time.LocalDate;

import static de.bankdesk.TestData.IBAN_GIRO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Import({LedgerAccountService.class, BookingQueryService.class, PendingBookingService.class})
class LedgerAccountServiceTest {

    @Autowired private TestEntityManager em;
    @Autowired private LedgerAccountService service;
    @Autowired private BookingQueryService queryService;

    private Account giro;
    private BookingEntry booking;

    @BeforeEach
    void setUp() {
        BankAccess access = em.persist(TestData.access("Testbank"));
        ChartOfAccounts skr03 = em.persist(new ChartOfAccounts("SKR03"));
        ChartOfAccounts skr04 = em.persist(new ChartOfAccounts("SKR04"));
        em.persist(new LedgerAccount(skr03, "4210", "Miete"));
        em.persist(new LedgerAccount(skr04, "4210", "Grundstücksaufwendungen"));
        em.persist(new LedgerAccount(skr04, "6310", "Miete (unbewegliche Wirtschaftsgüter)"));
        giro = TestData.account(access, IBAN_GIRO, "Giro");
        giro.setChartOfAccounts(skr03);
        em.persist(giro);
        booking = em.persist(TestData.booking(giro, LocalDate.of(2026, 11, 3), "-950.00", "a"));
        em.flush();
        em.clear();
    }

    @Test
    void speichertNummerUndLiefertBezeichnung() {
        BookingRow row = service.assign(booking.getId(), " 4210 ");

        assertThat(row.ledgerAccountNumber()).isEqualTo("4210");
        assertThat(row.ledgerAccountName()).isEqualTo("Miete");
        em.flush();
        em.clear();
        assertThat(queryService.bookings(giro.getId()))
                .extracting(BookingRow::ledgerAccountNumber, BookingRow::ledgerAccountName)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("4210", "Miete"));
    }

    @Test
    void nummerAusAnderemKontenplanHatKeineBezeichnung() {
        BookingRow row = service.assign(booking.getId(), "6310");

        assertThat(row.ledgerAccountNumber()).isEqualTo("6310");
        assertThat(row.ledgerAccountName()).isNull();
    }

    @Test
    void kontoOhneKontenplanSpeichertNummerOhneBezeichnung() {
        BankAccess access = em.persist(TestData.access("Zweitbank"));
        Account plain = em.persist(TestData.account(access, TestData.IBAN_TAGESGELD, "Tagesgeld"));
        BookingEntry other = em.persist(TestData.booking(plain, LocalDate.of(2026, 11, 4), "5.00", "b"));
        em.flush();
        em.clear();

        BookingRow row = service.assign(other.getId(), "4210");

        assertThat(row.ledgerAccountNumber()).isEqualTo("4210");
        assertThat(row.ledgerAccountName()).isNull();
        em.flush();
        em.clear();
        assertThat(queryService.bookings(plain.getId())).extracting(BookingRow::ledgerAccountName).containsOnlyNulls();
    }

    @Test
    void unbekannteNummerWirdOhneBezeichnungGespeichert() {
        BookingRow row = service.assign(booking.getId(), "9999");

        assertThat(row.ledgerAccountNumber()).isEqualTo("9999");
        assertThat(row.ledgerAccountName()).isNull();
    }

    @Test
    void leereEingabeEntferntDieZuordnung() {
        service.assign(booking.getId(), "4210");

        BookingRow row = service.assign(booking.getId(), "  ");

        assertThat(row.ledgerAccountNumber()).isNull();
        assertThat(row.ledgerAccountName()).isNull();
        em.flush();
        em.clear();
        assertThat(em.find(BookingEntry.class, booking.getId()).getLedgerAccountNumber()).isNull();
    }

    @Test
    void nurZiffernBisZehnStellenSindErlaubt() {
        assertThatThrownBy(() -> service.assign(booking.getId(), "42a0"))
                .isInstanceOf(ValidationException.class);
        assertThatThrownBy(() -> service.assign(booking.getId(), "12345678901"))
                .isInstanceOf(ValidationException.class);
        assertThat(em.find(BookingEntry.class, booking.getId()).getLedgerAccountNumber()).isNull();
    }

    @Test
    void bezeichnungWaehrendDerEingabeAusDemPlanOderAllenPlaenen() {
        long skr03 = giro.getChartOfAccounts().getId();

        assertThat(service.ledgerAccountName(skr03, " 4210 ")).contains("Miete");
        assertThat(service.ledgerAccountName(skr03, "421")).isEmpty();
        assertThat(service.ledgerAccountName(skr03, "6310")).isEmpty();
        assertThat(service.ledgerAccountName(null, "4210"))
                .contains("Miete (SKR03) · Grundstücksaufwendungen (SKR04)");
        assertThat(service.ledgerAccountName(null, "42a")).isEmpty();
        assertThat(service.ledgerAccountName(null, null)).isEmpty();
    }
}
