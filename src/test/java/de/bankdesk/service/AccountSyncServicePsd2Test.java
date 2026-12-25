package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.bank.BankConnector;
import de.bankdesk.bank.BankJobs;
import de.bankdesk.bank.mock.MockPsd2Connector;
import de.bankdesk.bank.psd2.ConsentRequiredException;
import de.bankdesk.bank.psd2.Psd2Connector;
import de.bankdesk.bank.psd2.Psd2Credentials;
import de.bankdesk.domain.AccessType;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.domain.BookingSource;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.BankAccessRepository;
import de.bankdesk.repo.BookingRepository;
import de.bankdesk.service.filter.ImportFilterChain;
import de.bankdesk.service.filter.LedgerRuleFilter;
import de.bankdesk.service.filter.PurposeCleanupFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.bean.override.mockito.MockitoSpyBean;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

/** PSD2-Abruf über den {@link MockPsd2Connector}: dieselbe Speicherung wie bei FinTS, ohne PIN. */
@DataJpaTest
@Import({AccountSyncService.class, DepotStore.class, BalanceHistory.class, AccountService.class, PinService.class, PendingBookingService.class,
        MockPsd2Connector.class, ImportFilterChain.class, LedgerRuleFilter.class, PurposeCleanupFilter.class,
        FixedClockConfig.class})
class AccountSyncServicePsd2Test {

    @Autowired private AccountSyncService service;
    @Autowired private AccountService accountService;
    @Autowired private BankAccessRepository accessRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private BookingRepository bookingRepository;
    @Autowired private PendingBookingService pendingBookings;
    @Autowired private Clock clock;
    @MockitoSpyBean private Psd2Connector psd2;
    @MockitoBean private Psd2KeyStore keyStore;
    @MockitoBean private de.bankdesk.bank.amazon.AmazonConnector amazonConnector;
    @MockitoBean private AmazonOrderStore amazonOrderStore;
    @MockitoBean private BankConnector fints;
    @MockitoBean private PinStore pinStore;

    private BankAccess access;
    private char[] loadedKey;

    @BeforeEach
    void setUp() {
        BankAccess psd2Access = TestData.access("ING Geschäft");
        psd2Access.setAccessType(AccessType.PSD2);
        psd2Access.setBankCode(null);
        psd2Access.setUserId(null);
        psd2Access.setPsd2ApplicationId("app-123");
        psd2Access.setPsd2AspspName("Mock-PSD2-Bank");
        psd2Access.setPsd2AspspCountry("DE");
        psd2Access.setPsd2SessionId(MockPsd2Connector.SESSION_ID);
        psd2Access.setPsd2ValidUntil(LocalDateTime.now(clock).plusDays(30));
        access = accessRepository.save(psd2Access);
        loadedKey = "-----BEGIN PRIVATE KEY-----".toCharArray();
        when(keyStore.load("app-123")).thenAnswer(i -> Optional.of(loadedKey));
    }

    private long accountId() {
        return accountRepository.findByBankAccessIdAndIban(access.getId(), MockPsd2Connector.IBAN).orElseThrow().getId();
    }

    @Test
    void speichertKontoSaldoUndUmsaetzeOhnePin() {
        SyncSummary summary = service.synchronize(access.getId(), PinEntry.stored(), true);

        assertThat(summary.accounts()).isEqualTo(1);
        assertThat(summary.newBookings()).isPositive();
        AccountView view = accountService.accounts(access.getId()).getFirst();
        assertThat(view.balance()).isEqualByComparingTo(new BigDecimal("5432.10"));
        assertThat(view.allows(BankJobs.TRANSFER)).isFalse();
        verifyNoInteractions(fints, pinStore);
    }

    @Test
    void paypalKontoOhneIbanWirdAngelegtUndWiedererkannt() {
        BankAccess paypal = accessRepository.findById(access.getId()).orElseThrow();
        paypal.setPsd2AspspName(MockPsd2Connector.PAYPAL);
        paypal.setPsd2SessionId(MockPsd2Connector.PAYPAL_SESSION_ID);
        accessRepository.save(paypal);

        SyncSummary first = service.synchronize(access.getId(), PinEntry.stored(), true);
        long bookings = bookingRepository.count();
        SyncSummary second = service.synchronize(access.getId(), PinEntry.stored(), true);

        assertThat(first.accounts()).isEqualTo(1);
        assertThat(first.newBookings()).isPositive();
        assertThat(second.newBookings()).isZero();
        assertThat(bookingRepository.count()).isEqualTo(bookings);
        var account = accountRepository.findByBankAccessIdAndAccountNumber(access.getId(), MockPsd2Connector.PAYPAL_ID)
                .orElseThrow();
        assertThat(account.getIban()).isNull();
        assertThat(accountRepository.count()).isEqualTo(1);
        AccountView view = accountService.accounts(access.getId()).getFirst();
        assertThat(view.balance()).isEqualByComparingTo(new BigDecimal("87.35"));
        assertThat(view.allows(BankJobs.TRANSFER)).isFalse();
        assertThat(bookingRepository.findAll()).extracting(BookingEntry::getCounterpartyEmail)
                .contains("shop@musterversand.example").doesNotContainNull();

        // Fehlt die E-Mail (Umsatz vor V21 gespeichert), trägt ein erneuter Abruf sie nach; keine Duplikate.
        bookingRepository.findAll().forEach(entry -> entry.setCounterpartyEmail(null));
        bookingRepository.flush();
        service.requestFullHistory(account.getId());
        SyncSummary third = service.synchronize(access.getId(), PinEntry.stored(), true);

        assertThat(third.newBookings()).isZero();
        assertThat(bookingRepository.count()).isEqualTo(bookings);
        assertThat(bookingRepository.findAll()).extracting(BookingEntry::getCounterpartyEmail).doesNotContainNull();
    }

    @Test
    void erneuterAbrufSpeichertKeineDuplikate() {
        service.synchronize(access.getId(), PinEntry.stored(), true);
        long first = bookingRepository.count();

        SyncSummary second = service.synchronize(access.getId(), PinEntry.stored(), true);

        assertThat(second.newBookings()).isZero();
        assertThat(bookingRepository.count()).isEqualTo(first);
    }

    @Test
    void vormerkungenWerdenNichtGespeichert() {
        service.synchronize(access.getId(), PinEntry.stored(), true);

        assertThat(pendingBookings.rows(accountId())).hasSize(1);
        assertThat(bookingRepository.findAll()).extracting(BookingEntry::getBookingDate)
                .allMatch(date -> date.isBefore(LocalDate.now(clock)));
    }

    @Test
    void tageMitImportiertenUmsaetzenWerdenUebersprungen() {
        service.synchronize(access.getId(), PinEntry.stored(), false);
        LocalDate monday = LocalDate.now(clock).with(java.time.DayOfWeek.MONDAY).minusWeeks(1);
        BookingEntry imported = new BookingEntry();
        imported.setAccount(accountRepository.findById(accountId()).orElseThrow());
        imported.setBookingDate(monday);
        imported.setAmount(new BigDecimal("1.00"));
        imported.setCurrency("EUR");
        imported.setSource(BookingSource.IMPORT);
        imported.setFingerprint("import-1");
        bookingRepository.save(imported);

        service.synchronize(access.getId(), PinEntry.stored(), true);

        assertThat(bookingRepository.findAll()).filteredOn(b -> b.getBookingDate().equals(monday))
                .singleElement().extracting(BookingEntry::getSource).isEqualTo(BookingSource.IMPORT);
    }

    @Test
    void schluesselWirdNachDemAbrufUeberschrieben() {
        service.synchronize(access.getId(), PinEntry.stored(), false);

        assertThat(loadedKey).containsOnly('\0');
        ArgumentCaptor<Psd2Credentials> credentials = ArgumentCaptor.forClass(Psd2Credentials.class);
        verify(psd2).synchronize(credentials.capture(), anyString(), any());
        assertThat(credentials.getValue().applicationId()).isEqualTo("app-123");
    }

    @Test
    void ohneSessionWirdFreigabeVerlangtOhneBankkontakt() {
        access.setPsd2SessionId(null);
        accessRepository.save(access);

        assertThatThrownBy(() -> service.synchronize(access.getId(), PinEntry.stored(), true))
                .isInstanceOf(ConsentRequiredException.class);
        verify(psd2, never()).synchronize(any(), any(), any());
    }

    @Test
    void abgelaufeneFreigabeWirdVerlangtOhneBankkontakt() {
        access.setPsd2ValidUntil(LocalDateTime.now(clock).minusMinutes(1));
        accessRepository.save(access);

        assertThatThrownBy(() -> service.synchronize(access.getId(), PinEntry.stored(), true))
                .isInstanceOf(ConsentRequiredException.class);
        verify(psd2, never()).synchronize(any(), any(), any());
    }

    @Test
    void vonDerBankAbgelehnteSessionWirdVerworfen() {
        doThrow(new ConsentRequiredException("abgelaufen")).when(psd2).synchronize(any(), any(), any());

        assertThatThrownBy(() -> service.synchronize(access.getId(), PinEntry.stored(), true))
                .isInstanceOf(ConsentRequiredException.class);

        assertThat(accessRepository.findById(access.getId()).orElseThrow().getPsd2SessionId()).isNull();
    }

    @Test
    void ohneSchluesselKlareMeldung() {
        when(keyStore.isAvailable()).thenReturn(true);
        when(keyStore.load("app-123")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.synchronize(access.getId(), PinEntry.stored(), true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Application-ID app-123")
                .hasMessageContaining("Standard-Schlüsselbund")
                .hasMessageContaining("anderen oder gesperrten Schlüsselbund")
                .hasMessageContaining("„app-123.pem“");
        verify(psd2, never()).synchronize(any(), any(), any());
    }

    @Test
    void ohneSchluesselbundEigeneMeldung() {
        when(keyStore.isAvailable()).thenReturn(false);
        when(keyStore.load("app-123")).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.synchronize(access.getId(), PinEntry.stored(), true))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("Schlüsselbund des Systems ist nicht erreichbar")
                .hasMessageNotContaining("app-123.pem");
        verify(psd2, never()).synchronize(any(), any(), any());
    }

    @Test
    void baldAblaufendeFreigabeWirdGemeldet() {
        SyncSummary fresh = service.synchronize(access.getId(), PinEntry.stored(), false);
        assertThat(fresh.warnings()).noneMatch(w -> w.contains("Freigabe"));

        access.setPsd2ValidUntil(LocalDateTime.now(clock).plusDays(5));
        accessRepository.save(access);
        SyncSummary expiring = service.synchronize(access.getId(), PinEntry.stored(), false);

        assertThat(expiring.warnings()).anyMatch(w -> w.contains("Freigabe erneuern"));
    }
}
