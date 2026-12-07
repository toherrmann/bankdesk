package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;

import java.time.LocalDate;

import static de.bankdesk.TestData.IBAN_GIRO;
import static de.bankdesk.TestData.IBAN_TAGESGELD;
import static org.assertj.core.api.Assertions.assertThat;

@DataJpaTest
@Import({AccountService.class, BookingQueryService.class, PendingBookingService.class})
class QueryServiceTest {

    @Autowired private TestEntityManager em;
    @Autowired private AccountService accountService;
    @Autowired private BookingQueryService bookingQueryService;

    @Test
    void liefertKontenAlsLesemodellMitZugang() {
        BankAccess access = em.persist(TestData.access("Testbank"));
        Account giro = TestData.account(access, IBAN_GIRO, null);
        giro.setAccountType("Girokonto");
        em.persist(giro);
        em.persist(TestData.account(access, IBAN_TAGESGELD, "Tagesgeld"));
        em.flush();
        em.clear();

        assertThat(accountService.accounts(access.getId()))
                .extracting(AccountView::displayName)
                .containsExactlyInAnyOrder("Girokonto", "Tagesgeld");
        AccountView view = accountService.account(giro.getId()).orElseThrow();
        assertThat(view.accessId()).isEqualTo(access.getId());
        assertThat(view.accessName()).isEqualTo("Testbank");
        assertThat(accountService.allAccounts()).hasSize(2);
        assertThat(accountService.account(-1L)).isEmpty();
    }

    @Test
    void anzeigenameFaelltAufIbanZurueck() {
        BankAccess access = em.persist(TestData.access("Testbank"));
        Account account = em.persist(TestData.account(access, IBAN_GIRO, " "));

        assertThat(accountService.account(account.getId()).orElseThrow().displayName())
                .isEqualTo("DE40 1234 5678 0000 1234 56");
    }

    @Test
    void liefertUmsaetzeNeuesteZuerst() {
        BankAccess access = em.persist(TestData.access("Testbank"));
        Account giro = em.persist(TestData.account(access, IBAN_GIRO, "Giro"));
        Account other = em.persist(TestData.account(access, IBAN_TAGESGELD, "Tagesgeld"));
        em.persist(TestData.booking(giro, LocalDate.of(2026, 11, 1), "1.00", "a"));
        em.persist(TestData.booking(giro, LocalDate.of(2026, 11, 5), "-2.00", "b"));
        em.persist(TestData.booking(other, LocalDate.of(2026, 11, 6), "3.00", "c"));
        em.flush();
        em.clear();

        assertThat(bookingQueryService.bookings(giro.getId()))
                .extracting(BookingRow::bookingDate)
                .containsExactly(LocalDate.of(2026, 11, 5), LocalDate.of(2026, 11, 1));
    }
}
