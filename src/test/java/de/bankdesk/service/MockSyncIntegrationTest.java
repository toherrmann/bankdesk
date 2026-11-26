package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.bank.BankInteraction;
import de.bankdesk.bank.mock.MockBankConnector;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.repo.BankAccessRepository;
import de.bankdesk.repo.BookingRepository;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

/** Abruf über die Mock-Bank bis in die Datenbank: der zweite Abruf darf nichts doppelt speichern. */
@DataJpaTest
@Import({AccountSyncService.class, AccountService.class, MockBankConnector.class, FixedClockConfig.class})
class MockSyncIntegrationTest {

    @Autowired private AccountSyncService service;
    @Autowired private AccountService accountService;
    @Autowired private BankAccessRepository accessRepository;
    @Autowired private BookingRepository bookingRepository;
    @MockitoBean private BankInteraction interaction;

    @Test
    void zweiterAbrufSpeichertKeineDuplikate() {
        BankAccess access = accessRepository.save(TestData.access("Mockbank"));

        SyncSummary first = service.synchronize(access.getId(), "1234".toCharArray(), true);
        long stored = bookingRepository.count();
        SyncSummary second = service.synchronize(access.getId(), "1234".toCharArray(), true);

        assertThat(first.accounts()).isEqualTo(2);
        assertThat(first.newBookings()).isPositive().isEqualTo((int) stored);
        assertThat(second.newAccounts()).isZero();
        assertThat(second.newBookings()).isZero();
        assertThat(bookingRepository.count()).isEqualTo(stored);
        assertThat(accountService.accounts(access.getId())).allSatisfy(a -> assertThat(a.balance()).isNotNull());
        verifyNoInteractions(interaction);
    }
}
