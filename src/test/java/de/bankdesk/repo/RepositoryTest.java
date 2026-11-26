package de.bankdesk.repo;

import de.bankdesk.TestData;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.Transfer;
import de.bankdesk.domain.TransferStatus;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.boot.jpa.test.autoconfigure.TestEntityManager;
import org.springframework.dao.DataIntegrityViolationException;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;

import static de.bankdesk.TestData.IBAN_GIRO;
import static de.bankdesk.TestData.IBAN_TAGESGELD;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Prüft Repositories und Schema (Flyway-Migrationen, Constraints, Kaskaden). */
@DataJpaTest
class RepositoryTest {

    @Autowired private TestEntityManager em;
    @Autowired private BankAccessRepository accessRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private BookingRepository bookingRepository;
    @Autowired private TransferRepository transferRepository;

    @Test
    void zugaengeWerdenNachNameSortiert() {
        accessRepository.save(TestData.access("Zebra-Bank"));
        accessRepository.save(TestData.access("Anker-Bank"));

        assertThat(accessRepository.findAllByOrderByNameAscIdAsc())
                .extracting(BankAccess::getName)
                .containsExactly("Anker-Bank", "Zebra-Bank");
    }

    @Test
    void kontenWerdenJeZugangUndIbanGefunden() {
        BankAccess access = em.persist(TestData.access("Bank"));
        BankAccess other = em.persist(TestData.access("Andere Bank"));
        em.persist(TestData.account(access, IBAN_TAGESGELD, "Tagesgeld"));
        em.persist(TestData.account(access, IBAN_GIRO, "Girokonto"));
        em.persist(TestData.account(other, IBAN_GIRO, "Girokonto bei anderer Bank"));

        assertThat(accountRepository.findByBankAccessIdOrderByNameAscIbanAsc(access.getId()))
                .extracting(Account::getName)
                .containsExactly("Girokonto", "Tagesgeld");
        assertThat(accountRepository.findByBankAccessIdAndIban(access.getId(), IBAN_GIRO))
                .get().extracting(Account::getName).isEqualTo("Girokonto");
        assertThat(accountRepository.findByBankAccessIdAndIban(access.getId(), "DE00")).isEmpty();
    }

    @Test
    void ibanIstJeZugangEindeutig() {
        BankAccess access = em.persist(TestData.access("Bank"));
        accountRepository.saveAndFlush(TestData.account(access, IBAN_GIRO, "Giro"));

        assertThatThrownBy(() -> accountRepository.saveAndFlush(TestData.account(access, IBAN_GIRO, "Doppelt")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void fingerprintIstJeKontoEindeutig() {
        BankAccess access = em.persist(TestData.access("Bank"));
        Account account = em.persist(TestData.account(access, IBAN_GIRO, "Giro"));
        LocalDate day = LocalDate.of(2026, 11, 2);
        bookingRepository.saveAndFlush(TestData.booking(account, day, "-3.50", "abc"));

        assertThatThrownBy(() -> bookingRepository.saveAndFlush(TestData.booking(account, day, "-3.50", "abc")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void liefertFingerprintsUndLetztesBuchungsdatum() {
        BankAccess access = em.persist(TestData.access("Bank"));
        Account giro = em.persist(TestData.account(access, IBAN_GIRO, "Giro"));
        Account tagesgeld = em.persist(TestData.account(access, IBAN_TAGESGELD, "Tagesgeld"));
        em.persist(TestData.booking(giro, LocalDate.of(2026, 10, 1), "10.00", "f1"));
        em.persist(TestData.booking(giro, LocalDate.of(2026, 11, 3), "-5.00", "f2"));
        em.persist(TestData.booking(tagesgeld, LocalDate.of(2026, 11, 20), "1.00", "f3"));

        assertThat(bookingRepository.findFingerprintsByAccountId(giro.getId())).containsExactlyInAnyOrder("f1", "f2");
        assertThat(bookingRepository.findLatestBookingDate(giro.getId())).contains(LocalDate.of(2026, 11, 3));
        assertThat(bookingRepository.findLatestBookingDate(-1L)).isEmpty();
        assertThat(bookingRepository.findByAccountIdOrderByBookingDateDescIdDesc(giro.getId()))
                .extracting(BookingEntry::getFingerprint)
                .containsExactly("f2", "f1");
    }

    @Test
    void loeschenEinesZugangsEntferntKontenUmsaetzeUndUeberweisungen() {
        BankAccess access = em.persist(TestData.access("Bank"));
        Account giro = em.persist(TestData.account(access, IBAN_GIRO, "Giro"));
        em.persist(TestData.booking(giro, LocalDate.of(2026, 11, 3), "-5.00", "f1"));
        Transfer transfer = new Transfer();
        transfer.setAccount(giro);
        transfer.setRecipientName("Erika Mustermann");
        transfer.setRecipientIban(IBAN_TAGESGELD);
        transfer.setAmount(new BigDecimal("1.00"));
        transfer.setCurrency("EUR");
        transfer.setPurpose("Test");
        transfer.setStatus(TransferStatus.ENTWURF);
        transfer.setCreatedAt(LocalDateTime.of(2026, 11, 26, 10, 0));
        em.persist(transfer);
        em.flush();
        em.clear();

        accessRepository.deleteWithDependentsById(access.getId());

        assertThat(accountRepository.count()).isZero();
        assertThat(bookingRepository.count()).isZero();
        assertThat(transferRepository.count()).isZero();
    }
}
