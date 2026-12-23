package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.ChartOfAccounts;
import de.bankdesk.domain.LedgerAccount;
import de.bankdesk.service.filter.FilterableBooking;
import de.bankdesk.service.filter.ImportFilterContext;
import de.bankdesk.service.filter.PurposeCleanupFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.context.annotation.Import;

import java.time.LocalDate;
import java.util.List;

import static de.bankdesk.TestData.IBAN_GIRO;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DataJpaTest
@Import({BookingEditService.class, LedgerAccountService.class})
class BookingEditServiceTest {

    @Autowired private TestEntityManager em;
    @Autowired private BookingEditService service;

    private BookingEntry booking;

    @BeforeEach
    void setUp() {
        BankAccess access = em.persist(TestData.access("Testbank"));
        ChartOfAccounts skr03 = em.persist(new ChartOfAccounts("SKR03"));
        em.persist(new LedgerAccount(skr03, "4210", "Miete"));
        Account giro = TestData.account(access, IBAN_GIRO, "Giro");
        giro.setChartOfAccounts(skr03);
        em.persist(giro);
        BookingEntry entry = TestData.booking(giro, LocalDate.of(2026, 11, 3), "-950.00", "a");
        entry.setPurpose("EREF+E2E-7 SVWZ+Miete November");
        entry.setDisplayPurpose("Miete November");
        entry.setEndToEndRef("E2E-7");
        booking = em.persist(entry);
        em.flush();
        em.clear();
    }

    private BookingEntry reload() {
        em.flush();
        em.clear();
        return em.find(BookingEntry.class, booking.getId());
    }

    @Test
    void speichertZweckUndSachkontoOriginalBleibt() {
        BookingRow row = service.update(booking.getId(), "  Miete November, Wohnung 3  ", "4210");

        assertThat(row.displayPurpose()).isEqualTo("Miete November, Wohnung 3");
        assertThat(row.ledgerAccountNumber()).isEqualTo("4210");
        assertThat(row.ledgerAccountName()).isEqualTo("Miete");
        BookingEntry saved = reload();
        assertThat(saved.getPurpose()).isEqualTo("EREF+E2E-7 SVWZ+Miete November");
        assertThat(saved.getFingerprint()).isEqualTo("a");
        assertThat(saved.isPurposeEdited()).isTrue();
        assertThat(saved.getEndToEndRef()).isEqualTo("E2E-7");
    }

    @Test
    void unveraenderterZweckGiltNichtAlsBearbeitet() {
        service.update(booking.getId(), "Miete November", "4210");

        assertThat(reload().isPurposeEdited()).isFalse();
    }

    @Test
    void leerraumAmRandGiltNichtAlsAenderung() {
        service.update(booking.getId(), "\n Miete November \n", null);

        assertThat(reload().isPurposeEdited()).isFalse();
    }

    @Test
    void bearbeiteterZweckBleibtBeimFilter() {
        service.update(booking.getId(), "Wohnung 3", null);
        BookingEntry saved = reload();

        int changed = new PurposeCleanupFilter().apply(List.of(new FilterableBooking(saved)),
                new ImportFilterContext(saved.getAccount().getId(), ImportFilterContext.Trigger.REAPPLY));

        assertThat(changed).isZero();
        assertThat(saved.getDisplayPurpose()).isEqualTo("Wohnung 3");
    }

    @Test
    void leererZweckStelltDenAufbereitetenWiederHer() {
        service.update(booking.getId(), "Wohnung 3", null);
        BookingRow row = service.update(booking.getId(), "  ", null);

        assertThat(row.displayPurpose()).isEqualTo("Miete November");
        assertThat(reload().isPurposeEdited()).isFalse();
    }

    @Test
    void leeresSachkontoEntferntDieZuordnung() {
        service.update(booking.getId(), "Miete November", "4210");

        BookingRow row = service.update(booking.getId(), "Miete November", "");

        assertThat(row.ledgerAccountNumber()).isNull();
    }

    @Test
    void ungueltigesSachkontoSpeichertNichts() {
        assertThatThrownBy(() -> service.update(booking.getId(), "Wohnung 3", "Miete"))
                .isInstanceOf(ValidationException.class);

        BookingEntry saved = reload();
        assertThat(saved.getDisplayPurpose()).isEqualTo("Miete November");
        assertThat(saved.isPurposeEdited()).isFalse();
    }

    @Test
    void zuLangerZweckIstEinFehler() {
        assertThatThrownBy(() -> service.update(booking.getId(), "x".repeat(2001), null))
                .isInstanceOf(ValidationException.class)
                .hasMessageContaining("2000");
    }
}
