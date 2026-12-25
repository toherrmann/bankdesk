package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.bank.BankConnector;
import de.bankdesk.bank.BankJobs;
import de.bankdesk.bank.amazon.AmazonConnector;
import de.bankdesk.bank.amazon.AmazonProbe;
import de.bankdesk.bank.mock.MockAmazonBrowser;
import de.bankdesk.bank.psd2.Psd2Connector;
import de.bankdesk.domain.AccessType;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.BankAccessRepository;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.repo.AmazonOrderRepository;
import de.bankdesk.repo.BookingRepository;
import de.bankdesk.service.filter.AmazonOrderFilter;
import de.bankdesk.service.filter.FilterableBooking;
import de.bankdesk.service.filter.ImportFilterChain;
import de.bankdesk.service.filter.ImportFilterContext;
import de.bankdesk.service.filter.PurposeCleanupFilter;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.verifyNoInteractions;

/** Amazon-Abruf über den {@link MockAmazonBrowser}: ohne PIN, Konto ohne IBAN, gespeichert wie bei den Banken. */
@DataJpaTest
@Import({AccountSyncService.class, DepotStore.class, BalanceHistory.class, AccountService.class, PinService.class,
        PendingBookingService.class, AmazonConnector.class, MockAmazonBrowser.class, AmazonProbe.class,
        AmazonOrderStore.class, AmazonPaymentMatcher.class, ImportFilterChain.class, PurposeCleanupFilter.class, AmazonOrderFilter.class,
        FixedClockConfig.class})
class AccountSyncServiceAmazonTest {

    @Autowired private AccountSyncService service;
    @Autowired private AccountService accountService;
    @Autowired private BankAccessRepository accessRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private BookingRepository bookingRepository;
    @Autowired private AmazonOrderRepository orderRepository;
    @Autowired private AmazonOrderFilter filter;
    @MockitoBean private Psd2Connector psd2;
    @MockitoBean private Psd2KeyStore keyStore;
    @MockitoBean private BankConnector fints;
    @MockitoBean private PinStore pinStore;

    private BankAccess access;

    @BeforeEach
    void setUp() {
        BankAccess amazon = TestData.access("Amazon");
        amazon.setAccessType(AccessType.AMAZON);
        amazon.setBankCode(null);
        amazon.setUserId(null);
        access = accessRepository.save(amazon);
    }

    @Test
    void kontoOhneIbanOhnePinUndOhneAuftraege() {
        SyncSummary first = service.synchronize(access.getId(), PinEntry.stored(), true);
        SyncSummary second = service.synchronize(access.getId(), PinEntry.stored(), true);

        assertThat(first.accounts()).isEqualTo(1);
        assertThat(first.newAccounts()).isEqualTo(1);
        assertThat(second.newAccounts()).isZero();
        assertThat(accountRepository.findByBankAccessIdAndAccountNumber(access.getId(), AmazonConnector.ACCOUNT_ID))
                .isPresent();
        AccountView view = accountService.accounts(access.getId()).getFirst();
        assertThat(view.iban()).isNull();
        assertThat(view.allows(BankJobs.TRANSFER)).isFalse();
        verifyNoInteractions(fints, pinStore, psd2);
    }

    @Test
    void zahlungenMitArtikelnOhneDuplikate() {
        SyncSummary first = service.synchronize(access.getId(), PinEntry.stored(), true);
        SyncSummary second = service.synchronize(access.getId(), PinEntry.stored(), true);

        assertThat(first.newBookings()).isEqualTo(12); // zehn Zahlungen, eine Erstattung, eine alte Bestellung
        assertThat(second.newBookings()).isZero();
        long accountId = accountRepository.findByBankAccessIdAndAccountNumber(access.getId(),
                AmazonConnector.ACCOUNT_ID).orElseThrow().getId();
        List<BookingEntry> bookings = bookingRepository.findByAccountIdOrderByBookingDateDescIdDesc(accountId);
        assertThat(bookings).hasSize(12);
        assertThat(bookings).allSatisfy(b -> {
            assertThat(b.getPurpose()).startsWith("Bestellnr. 302-");
            assertThat(b.getBankReference()).matches("302-\\d{7}-\\d{7}");
            assertThat(b.isPurposeEdited()).isFalse();
        });
        assertThat(bookings).extracting(BookingEntry::getDisplayPurpose)
                .contains("2× USB-C-Ladekabel, 2 m", "Erstattung: Pfeffermühle aus Holz", "Pfeffermühle aus Holz",
                        "Wörterbuch Englisch–Deutsch");
        assertThat(orderRepository.findAll()).hasSize(11)
                .allSatisfy(order -> assertThat(order.getItems()).hasSize(1));
    }

    @Test
    void bearbeiteterZweckBleibt() {
        service.synchronize(access.getId(), PinEntry.stored(), true);
        long accountId = accountRepository.findByBankAccessIdAndAccountNumber(access.getId(),
                AmazonConnector.ACCOUNT_ID).orElseThrow().getId();
        BookingEntry entry = bookingRepository.findByAccountIdOrderByBookingDateDescIdDesc(accountId).getFirst();
        entry.setDisplayPurpose("Geschenk für Max");
        entry.setPurposeEdited(true);
        BookingEntry other = bookingRepository.findByAccountIdOrderByBookingDateDescIdDesc(accountId).get(1);
        other.setDisplayPurpose(null);

        int changed = filter.apply(List.of(new FilterableBooking(entry), new FilterableBooking(other)),
                new ImportFilterContext(accountId, ImportFilterContext.Trigger.REAPPLY));

        assertThat(changed).isEqualTo(1);
        assertThat(entry.getDisplayPurpose()).isEqualTo("Geschenk für Max");
        assertThat(other.getDisplayPurpose()).isNotBlank();
    }

    @Test
    void gespeicherteDoppeltKodierteTitelRepariertDerFilter() {
        service.synchronize(access.getId(), PinEntry.stored(), true);
        long accountId = accountRepository.findByBankAccessIdAndAccountNumber(access.getId(),
                AmazonConnector.ACCOUNT_ID).orElseThrow().getId();
        // wie vor der Reparatur gespeichert
        de.bankdesk.domain.AmazonOrder order = orderRepository.findAll().stream()
                .filter(o -> o.getOrderId().equals("302-0000999-0000999")).findFirst().orElseThrow();
        order.getItems().clear();
        order.getItems().add(new de.bankdesk.domain.AmazonOrderItem("W\u00C3\u00B6rterbuch", 1));
        orderRepository.saveAndFlush(order);
        BookingEntry entry = bookingRepository.findByAccountIdOrderByBookingDateDescIdDesc(accountId).getLast();

        filter.apply(List.of(new FilterableBooking(entry)),
                new ImportFilterContext(accountId, ImportFilterContext.Trigger.REAPPLY));

        assertThat(entry.getDisplayPurpose()).isEqualTo("Wörterbuch");
    }

    @Test
    void leererErsterAbrufHaeltAeltereZahlungenNichtFuerBekannt() {
        // wie nach einem Abruf, der keine Zahlung erkannt hat: Konto „vollständig“, aber ohne Umsätze
        service.synchronize(access.getId(), PinEntry.stored(), true);
        long accountId = accountRepository.findByBankAccessIdAndAccountNumber(access.getId(),
                AmazonConnector.ACCOUNT_ID).orElseThrow().getId();
        bookingRepository.deleteAll(bookingRepository.findByAccountIdOrderByBookingDateDescIdDesc(accountId));
        assertThat(accountRepository.findById(accountId).orElseThrow().isBookingHistoryComplete()).isTrue();

        SyncSummary again = service.synchronize(access.getId(), PinEntry.stored(), true);

        assertThat(again.newBookings()).isEqualTo(12);
    }
}
