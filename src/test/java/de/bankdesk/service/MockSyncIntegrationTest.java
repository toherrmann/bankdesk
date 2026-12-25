package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.bank.BankInteraction;
import de.bankdesk.bank.mock.MockBankConnector;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.BankAccessRepository;
import de.bankdesk.repo.BookingRepository;
import de.bankdesk.service.filter.ImportFilterChain;
import de.bankdesk.service.filter.LedgerRuleFilter;
import de.bankdesk.service.filter.PurposeCleanupFilter;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;
import java.util.Optional;

import static de.bankdesk.service.FixedClockConfig.TODAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

/** Abruf über die Mock-Bank bis in die Datenbank: weitere Abrufe dürfen nichts doppelt speichern. */
@DataJpaTest
@Import({AccountSyncService.class, DepotStore.class, BalanceHistory.class, BookingQueryService.class, AccountService.class, PinService.class, PendingBookingService.class, MockBankConnector.class,
        ImportFilterChain.class, LedgerRuleFilter.class, PurposeCleanupFilter.class, FixedClockConfig.class})
class MockSyncIntegrationTest {

    @Autowired private AccountSyncService service;
    @Autowired private AccountService accountService;
    @Autowired private BankAccessRepository accessRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private BookingRepository bookingRepository;
    @Autowired private BookingQueryService bookingQueryService;
    @Autowired private de.bankdesk.repo.AccountBalanceRepository balanceRepository;
    @Autowired private de.bankdesk.repo.DepotPositionRepository positionRepository;
    @Autowired private de.bankdesk.repo.DepotTransactionRepository depotTransactionRepository;
    @MockitoBean private BankInteraction interaction;
    @MockitoBean private PinStore pinStore;
    @MockitoBean private de.bankdesk.bank.psd2.Psd2Connector psd2Connector;
    @MockitoBean private de.bankdesk.bank.amazon.AmazonConnector amazonConnector;
    @MockitoBean private AmazonOrderStore amazonOrderStore;
    @MockitoBean private Psd2KeyStore psd2KeyStore;

    @Test
    void zweiterAbrufSpeichertKeineDuplikate() {
        BankAccess access = accessRepository.save(TestData.access("Mockbank"));
        when(interaction.askTan(any(), anyString())).thenReturn(Optional.of("123456"));

        SyncSummary first = service.synchronize(access.getId(), new PinEntry("1234".toCharArray(), false), true);
        long stored = bookingRepository.count();
        long depotStored = depotTransactionRepository.count();
        long positions = positionRepository.count();
        SyncSummary second = service.synchronize(access.getId(), new PinEntry("1234".toCharArray(), false), true);

        assertThat(first.accounts()).isEqualTo(4);
        // Wertpapierumsätze zählen bei den neuen Umsätzen mit (Rundruf-Bericht).
        assertThat(depotStored).isPositive();
        assertThat(first.newBookings()).isPositive().isEqualTo((int) (stored + depotStored));
        assertThat(second.newAccounts()).isZero();
        assertThat(second.newBookings()).isZero();
        assertThat(bookingRepository.count()).isEqualTo(stored);
        assertThat(depotTransactionRepository.count()).isEqualTo(depotStored);
        // Gleicher Tag: der Bestand wird ersetzt, nicht verdoppelt.
        assertThat(positions).isEqualTo(3);
        assertThat(positionRepository.count()).isEqualTo(positions);
        assertThat(accountService.accounts(access.getId())).allSatisfy(a -> assertThat(a.balance()).isNotNull());
        assertThat(bookingRepository.findAll()).anyMatch(b -> b.getBookingDate().isBefore(TODAY.minusDays(365)));
        // Nur der erste, vollständige Abruf reicht über 90 Tage zurück und braucht eine TAN.
        verify(interaction, times(1)).askTan(any(), anyString());
    }

    @Test
    void saldoJeUmsatzPasstZumKontosaldoUndTagesgeldZeigtDieLuecke() {
        BankAccess access = accessRepository.save(TestData.access("Mockbank"));
        when(interaction.askTan(any(), anyString())).thenReturn(Optional.of("123456"));
        service.synchronize(access.getId(), new PinEntry("1234".toCharArray(), false), true);

        Account giro = accountRepository.findAll().stream().filter(a -> "Girokonto".equals(a.getName()))
                .findFirst().orElseThrow();
        Account savings = accountRepository.findAll().stream().filter(a -> "Tagesgeld".equals(a.getName()))
                .findFirst().orElseThrow();
        List<BookingRow> giroRows = bookingQueryService.bookings(giro.getId()).stream()
                .filter(row -> !row.pending()).toList();
        assertThat(giroRows).allSatisfy(row ->
                assertThat(row.balance().source()).isEqualTo(RunningBalance.Source.BANK));
        assertThat(giroRows.getFirst().balance().amount()).isEqualByComparingTo(giro.getBalance());
        assertThat(bookingQueryService.bookings(savings.getId()))
                .filteredOn(row -> row.balance().source() == RunningBalance.Source.GAP).hasSize(1);
        // Saldo-Historie: Tagesendstände aus den Umsätzen und der heutige Saldo
        assertThat(balanceRepository.findByAccountIdOrderByBalanceDateAsc(giro.getId()))
                .hasSizeGreaterThan(10)
                .last().satisfies(b -> assertThat(b.getAmount()).isEqualByComparingTo(giro.getBalance()));
    }

    @Test
    void nachholabrufFuerAlteKontenSpeichertKeineDuplikate() {
        BankAccess access = accessRepository.save(TestData.access("Mockbank"));
        when(interaction.askTan(any(), anyString())).thenReturn(Optional.of("123456"));
        service.synchronize(access.getId(), new PinEntry("1234".toCharArray(), false), true);
        long all = bookingRepository.count();
        // Zustand wie nach dem früheren 90-Tage-Abruf: ältere Umsätze fehlen, Historie unvollständig.
        bookingRepository.deleteAll(bookingRepository.findAll().stream()
                .filter(b -> b.getBookingDate().isBefore(TODAY.minusDays(90))).toList());
        for (Account account : accountRepository.findAll()) {
            account.setBookingHistoryComplete(false);
            accountRepository.save(account);
        }
        long recent = bookingRepository.count();

        SyncSummary backfill = service.synchronize(access.getId(), new PinEntry("1234".toCharArray(), false), true);

        assertThat(recent).isLessThan(all);
        assertThat(backfill.newBookings()).isEqualTo((int) (all - recent));
        assertThat(depotTransactionRepository.count()).isPositive();
        assertThat(bookingRepository.count()).isEqualTo(all);
    }
}
