package de.bankdesk.repo;

import de.bankdesk.TestData;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.BookingSource;
import de.bankdesk.domain.ChartOfAccounts;
import de.bankdesk.domain.LedgerAccount;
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
    @Autowired private LedgerAccountRepository ledgerAccountRepository;
    @Autowired private ChartOfAccountsRepository chartRepository;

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
    void sachkontoNummerIstJeKontenplanEindeutig() {
        ChartOfAccounts skr03 = em.persist(new ChartOfAccounts("SKR03"));
        ChartOfAccounts skr04 = em.persist(new ChartOfAccounts("SKR04"));
        ledgerAccountRepository.saveAndFlush(new LedgerAccount(skr03, "4210", "Miete"));
        ledgerAccountRepository.saveAndFlush(new LedgerAccount(skr04, "4210", "Grundstücksaufwendungen"));

        assertThat(ledgerAccountRepository.findByChartOfAccountsIdAndNumber(skr03.getId(), "4210"))
                .map(LedgerAccount::getName).contains("Miete");
        assertThat(ledgerAccountRepository.findByChartOfAccountsIdAndNumber(skr04.getId(), "4210"))
                .map(LedgerAccount::getName).contains("Grundstücksaufwendungen");
        assertThatThrownBy(() -> ledgerAccountRepository.saveAndFlush(new LedgerAccount(skr03, "4210", "Doppelt")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void kontoWirdMitZugangUndKontenplanGeladen() {
        ChartOfAccounts skr03 = em.persist(new ChartOfAccounts("SKR03"));
        BankAccess access = em.persist(TestData.access("Bank"));
        Account account = TestData.account(access, IBAN_GIRO, "Giro");
        account.setChartOfAccounts(skr03);
        em.persist(account);
        em.flush();
        em.clear();

        Account loaded = accountRepository.findWithBankAccessById(account.getId()).orElseThrow();

        // Sonst LazyInitializationException, wenn AccountView.of außerhalb der Transaktion läuft
        assertThat(org.hibernate.Hibernate.isInitialized(loaded.getBankAccess())).isTrue();
        assertThat(org.hibernate.Hibernate.isInitialized(loaded.getChartOfAccounts())).isTrue();
        assertThat(accountRepository.findAllByOrderByBankAccessNameAscNameAscIbanAsc())
                .allMatch(a -> org.hibernate.Hibernate.isInitialized(a.getChartOfAccounts()));
    }

    @Test
    void kontenplanNameIstEindeutig() {
        chartRepository.saveAndFlush(new ChartOfAccounts("SKR03"));

        assertThat(chartRepository.findByName("SKR03")).isPresent();
        assertThatThrownBy(() -> chartRepository.saveAndFlush(new ChartOfAccounts("SKR03")))
                .isInstanceOf(DataIntegrityViolationException.class);
    }

    @Test
    void loeschenEinesKontenplansEntferntSachkontenUndLoestDieKontozuordnung() {
        ChartOfAccounts skr03 = em.persist(new ChartOfAccounts("SKR03"));
        ChartOfAccounts other = em.persist(new ChartOfAccounts("Privat"));
        em.persist(new LedgerAccount(skr03, "4210", "Miete"));
        em.persist(new LedgerAccount(other, "100", "Haushalt"));
        BankAccess access = em.persist(TestData.access("Bank"));
        Account account = TestData.account(access, IBAN_GIRO, "Giro");
        account.setChartOfAccounts(skr03);
        em.persist(account);
        BookingEntry booking = TestData.booking(account, LocalDate.of(2026, 11, 3), "-950.00", "a");
        booking.setLedgerAccountNumber("4210");
        em.persist(booking);
        em.flush();

        assertThat(chartRepository.deleteWithDependentsById(skr03.getId())).isEqualTo(1);

        assertThat(chartRepository.findAllByOrderByNameAsc()).extracting(ChartOfAccounts::getName)
                .containsExactly("Privat");
        assertThat(ledgerAccountRepository.findAll()).extracting(LedgerAccount::getNumber).containsExactly("100");
        assertThat(accountRepository.findById(account.getId()).orElseThrow().getChartOfAccounts()).isNull();
        assertThat(bookingRepository.findById(booking.getId()).orElseThrow().getLedgerAccountNumber())
                .isEqualTo("4210");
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
    void quelleIstStandardmaessigBankabrufUndTageJeQuelle() {
        BankAccess access = em.persist(TestData.access("Bank"));
        Account giro = em.persist(TestData.account(access, IBAN_GIRO, "Giro"));
        Account tagesgeld = em.persist(TestData.account(access, IBAN_TAGESGELD, "Tagesgeld"));
        LocalDate day1 = LocalDate.of(2026, 8, 1);
        LocalDate day2 = LocalDate.of(2026, 9, 7);
        em.persist(TestData.booking(giro, day1, "-1.00", "i1")).setSource(BookingSource.IMPORT);
        em.persist(TestData.booking(giro, day1, "-2.00", "i2")).setSource(BookingSource.IMPORT);
        BookingEntry bank = em.persist(TestData.booking(giro, day2, "-3.00", "b1"));
        em.persist(TestData.booking(tagesgeld, LocalDate.of(2026, 7, 1), "1.00", "x"))
                .setSource(BookingSource.IMPORT);
        em.flush();

        assertThat(bank.getSource()).isEqualTo(BookingSource.BANK);
        assertThat(bookingRepository.findBookingDates(giro.getId())).containsExactlyInAnyOrder(day1, day2);
        assertThat(bookingRepository.findImportedBookingDates(giro.getId())).containsExactly(day1);
    }

    @Test
    void migrationSetztBankabrufAlsVorgabe() {
        BankAccess access = em.persist(TestData.access("Bank"));
        Account giro = em.persist(TestData.account(access, IBAN_GIRO, "Giro"));
        em.flush();
        em.getEntityManager().createNativeQuery("INSERT INTO booking_entry (id, account_id, booking_date, amount, "
                + "fingerprint) VALUES (999999, " + giro.getId() + ", DATE '2026-01-02', 1.00, 'alt')").executeUpdate();
        em.clear();

        assertThat(bookingRepository.findById(999999L)).get()
                .extracting(BookingEntry::getSource).isEqualTo(BookingSource.BANK);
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
