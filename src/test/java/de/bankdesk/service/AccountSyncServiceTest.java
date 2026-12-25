package de.bankdesk.service;

import java.util.Optional;
import de.bankdesk.bank.WrongPinException;
import de.bankdesk.TestData;
import de.bankdesk.bank.BankConnector;
import de.bankdesk.bank.BankEndpoint;
import de.bankdesk.bank.BankLogin;
import de.bankdesk.bank.SyncRequest;
import de.bankdesk.bank.SyncResult;
import de.bankdesk.bank.SyncResult.AccountData;
import de.bankdesk.bank.SyncResult.BalanceData;
import de.bankdesk.bank.SyncResult.BookingData;
import de.bankdesk.bank.UserCancelledException;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.BankAccessRepository;
import de.bankdesk.repo.BookingRepository;
import de.bankdesk.repo.LedgerRuleRepository;
import de.bankdesk.domain.LedgerRule;
import de.bankdesk.domain.RuleField;
import de.bankdesk.domain.RuleOperator;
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

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.util.List;
import java.util.concurrent.atomic.AtomicReference;

import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.doAnswer;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.anyString;
import static de.bankdesk.TestData.IBAN_GIRO;
import static de.bankdesk.TestData.IBAN_TAGESGELD;
import static de.bankdesk.service.FixedClockConfig.TODAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

@DataJpaTest
@Import({AccountSyncService.class, DepotStore.class, BalanceHistory.class, AccountService.class, PinService.class, PendingBookingService.class,
        BookingQueryService.class, ImportFilterChain.class, LedgerRuleFilter.class, PurposeCleanupFilter.class, FixedClockConfig.class})
class AccountSyncServiceTest {

    @Autowired private AccountSyncService service;
    @Autowired private AccountService accountService;
    @Autowired private BankAccessRepository accessRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private BookingRepository bookingRepository;
    @Autowired private LedgerRuleRepository ruleRepository;
    @Autowired private PendingBookingService pendingBookings;
    @Autowired private BookingQueryService bookingQueryService;
    @Autowired private de.bankdesk.repo.AccountBalanceRepository balanceRepository;
    @Autowired private de.bankdesk.repo.DepotPositionRepository positionRepository;
    @Autowired private de.bankdesk.repo.DepotTransactionRepository depotTransactionRepository;
    @MockitoBean private BankConnector connector;
    @MockitoBean private PinStore pinStore;
    @MockitoBean private de.bankdesk.bank.psd2.Psd2Connector psd2Connector;
    @MockitoBean private de.bankdesk.bank.amazon.AmazonConnector amazonConnector;
    @MockitoBean private AmazonOrderStore amazonOrderStore;
    @MockitoBean private Psd2KeyStore psd2KeyStore;

    private BankAccess access;

    @BeforeEach
    void setUp() {
        access = accessRepository.save(TestData.access("Testbank"));
    }

    private static AccountData giro(BigDecimal balance, List<BookingData> bookings) {
        return new AccountData(IBAN_GIRO, "TESTDEFFXXX", "Girokonto", "Girokonto", "EUR", "Erika Mustermann",
                balance == null ? null : new BalanceData(balance, "EUR", LocalDateTime.of(2026, 11, 26, 9, 30)),
                bookings);
    }

    private static AccountData giroWithPending(List<BookingData> bookings, List<BookingData> pending) {
        return new AccountData(IBAN_GIRO, "TESTDEFFXXX", "Girokonto", "Girokonto", "EUR", "Erika Mustermann",
                null, bookings, pending);
    }

    private long giroId() {
        return accountRepository.findByBankAccessIdAndIban(access.getId(), IBAN_GIRO).orElseThrow().getId();
    }

    private static BookingData booking(LocalDate date, String amount, String counterparty, String purpose) {
        return new BookingData(date, date, new BigDecimal(amount), "EUR", counterparty, null, purpose, null);
    }

    private static PinEntry entered(String pin) {
        return new PinEntry(pin.toCharArray(), false);
    }

    private void bankReturns(AccountData... accounts) {
        when(connector.synchronize(any(), any(), any()))
                .thenReturn(new SyncResult(List.of(accounts), List.of(), null));
    }

    private static final java.util.Set<String> DEPOT_JOBS = java.util.Set.of("HKWPD", "HKWDU");

    /** Depot ohne IBAN (wie bei der Deutschen Bank) mit Bestand und Umsätzen. */
    private static AccountData depot(LocalDate snapshot, List<de.bankdesk.bank.SyncResult.PositionData> positions,
                                     List<de.bankdesk.bank.SyncResult.DepotTransactionData> transactions) {
        return new AccountData(null, null, "Depot", "30", "EUR", null,
                new BalanceData(new BigDecimal("1000.00"), "EUR", null), null, null, DEPOT_JOBS, "0123456789",
                new de.bankdesk.bank.SyncResult.DepotData(snapshot, positions, transactions));
    }

    private static de.bankdesk.bank.SyncResult.PositionData position(String isin, String quantity) {
        return new de.bankdesk.bank.SyncResult.PositionData(isin, null, "Fonds " + isin, new BigDecimal(quantity),
                false, new BigDecimal("10.00"), false, "EUR", null, new BigDecimal(quantity).multiply(BigDecimal.TEN),
                "EUR", null);
    }

    private static de.bankdesk.bank.SyncResult.DepotTransactionData trade(LocalDate date, String quantity) {
        return new de.bankdesk.bank.SyncResult.DepotTransactionData(date, date.plusDays(2), "DE0000000001", null,
                "Fonds", new BigDecimal(quantity), new BigDecimal("-100.00"), "EUR", null, "Kauf", null, false);
    }

    @Test
    void depotOhneIbanSpeichertBestandUndUmsaetzeOhneDuplikate() {
        bankReturns(depot(TODAY, List.of(position("DE0000000001", "5"), position("DE0000000002", "1.5")),
                List.of(trade(TODAY.minusDays(3), "2"), trade(TODAY.minusDays(3), "2"))));

        SyncSummary first = service.synchronize(access.getId(), entered("1234"), true);
        SyncSummary second = service.synchronize(access.getId(), entered("1234"), true);

        long depotId = accountRepository.findByBankAccessIdAndAccountNumber(access.getId(), "0123456789")
                .orElseThrow().getId();
        assertThat(first.newBookings()).isEqualTo(2);
        assertThat(first.accountResults().getFirst().newBookings()).isEqualTo(2);
        assertThat(second.newBookings()).isZero();
        assertThat(depotTransactionRepository.findByAccountIdOrderByTradeDateDescIdDesc(depotId)).hasSize(2)
                .allSatisfy(t -> assertThat(t.getQuantity()).isEqualByComparingTo("2"));
        assertThat(positionRepository.findSnapshotDates(depotId)).containsExactly(TODAY);
        assertThat(positionRepository.findByAccountIdAndSnapshotDateOrderByNameAscIdAsc(depotId, TODAY))
                .extracting(de.bankdesk.domain.DepotPosition::getIsin)
                .containsExactly("DE0000000001", "DE0000000002");
        assertThat(bookingRepository.count()).isZero();
        AccountView view = accountService.accounts(access.getId()).getFirst();
        assertThat(view.isDepot()).isTrue();
        assertThat(view.balance()).isEqualByComparingTo("1000.00");
    }

    @Test
    void depotbestandJeStichtagSelberTagWirdErsetzt() {
        bankReturns(depot(TODAY.minusDays(1), List.of(position("DE0000000001", "5")), null));
        service.synchronize(access.getId(), entered("1234"), false);
        bankReturns(depot(TODAY, List.of(position("DE0000000001", "5"), position("DE0000000002", "1")), null));
        service.synchronize(access.getId(), entered("1234"), false);
        bankReturns(depot(TODAY, List.of(position("DE0000000001", "7")), null));
        service.synchronize(access.getId(), entered("1234"), false);

        long depotId = accountRepository.findAll().getFirst().getId();
        assertThat(positionRepository.findSnapshotDates(depotId)).containsExactly(TODAY, TODAY.minusDays(1));
        assertThat(positionRepository.findByAccountIdAndSnapshotDateOrderByNameAscIdAsc(depotId, TODAY))
                .singleElement().satisfies(p -> assertThat(p.getQuantity()).isEqualByComparingTo("7"));
        assertThat(positionRepository.findByAccountIdAndSnapshotDateOrderByNameAscIdAsc(depotId,
                TODAY.minusDays(1))).hasSize(1);
    }

    @Test
    void depotOhneStichtagDerBankNimmtHeuteUndFlatexDepotMitIbanWirdErkannt() {
        bankReturns(new AccountData(IBAN_TAGESGELD, null, "Depot", null, "EUR", null, null, null, null,
                DEPOT_JOBS, null, new de.bankdesk.bank.SyncResult.DepotData(null,
                List.of(position("DE0000000001", "1")), null)));
        service.synchronize(access.getId(), entered("1234"), false);

        long depotId = accountRepository.findByBankAccessIdAndIban(access.getId(), IBAN_TAGESGELD).orElseThrow()
                .getId();
        assertThat(positionRepository.findSnapshotDates(depotId)).containsExactly(TODAY);
        assertThat(accountService.accounts(access.getId()).getFirst().isDepot()).isTrue();
    }

    @Test
    void depotumsaetzeAbDemLetztenHandelstag() {
        bankReturns(depot(null, null, List.of(trade(TODAY.minusDays(10), "1"), trade(TODAY.minusDays(4), "1"))));
        service.synchronize(access.getId(), entered("1234"), true);
        service.synchronize(access.getId(), entered("1234"), true);

        ArgumentCaptor<SyncRequest> request = ArgumentCaptor.forClass(SyncRequest.class);
        verify(connector, org.mockito.Mockito.times(2)).synchronize(any(), any(), request.capture());
        assertThat(request.getAllValues().get(0).sinceFor("0123456789")).isNull();
        assertThat(request.getAllValues().get(1).sinceFor("0123456789")).isEqualTo(TODAY.minusDays(4));
    }

    @Test
    void speichertNeueKontenMitSaldo() {
        bankReturns(giro(new BigDecimal("1234.56"), null),
                new AccountData(IBAN_TAGESGELD, null, "Tagesgeld", null, "EUR", null, null, null));

        SyncSummary summary = service.synchronize(access.getId(), entered("1234"), false);

        assertThat(summary.accounts()).isEqualTo(2);
        assertThat(summary.newAccounts()).isEqualTo(2);
        assertThat(summary.newBookings()).isZero();
        List<AccountView> views = accountService.accounts(access.getId());
        assertThat(views).extracting(AccountView::iban).containsExactly(IBAN_GIRO, IBAN_TAGESGELD);
        AccountView giro = views.getFirst();
        assertThat(giro.balance()).isEqualByComparingTo("1234.56");
        assertThat(giro.balanceTimestamp()).isEqualTo(LocalDateTime.of(2026, 11, 26, 9, 30));
        assertThat(giro.ownerName()).isEqualTo("Erika Mustermann");
        assertThat(giro.bic()).isEqualTo("TESTDEFFXXX");
    }

    @Test
    void merktFreigeschalteteGeschaeftsvorfaelleUndUnbekanntBleibtNull() {
        bankReturns(new AccountData(IBAN_GIRO, null, "Girokonto", null, "EUR", null, null, null, null,
                java.util.Set.of("HKSAL", "HKIPZ", "HKCCS")));
        service.synchronize(access.getId(), entered("1234"), false);

        AccountView giro = accountService.accounts(access.getId()).getFirst();
        assertThat(giro.allowedJobs()).containsExactlyInAnyOrder("HKCCS", "HKIPZ", "HKSAL");
        assertThat(giro.allows("HKIPZ")).isTrue();
        assertThat(giro.allows("HKCDE")).isFalse();
        assertThat(accountRepository.findAll().getFirst().getAllowedJobs()).isEqualTo("HKCCS,HKIPZ,HKSAL");

        bankReturns(new AccountData(IBAN_GIRO, null, "Girokonto", null, "EUR", null, null, null));
        service.synchronize(access.getId(), entered("1234"), false);

        AccountView unknown = accountService.accounts(access.getId()).getFirst();
        assertThat(unknown.allowedJobs()).isNull();
        assertThat(unknown.allows("HKCDE")).isTrue();
    }

    @Test
    void liefertDasErgebnisJeKonto() {
        bankReturns(giro(new BigDecimal("100.00"), List.of(booking(TODAY.minusDays(1), "-42.10", "Supermarkt", "Einkauf"))));
        service.synchronize(access.getId(), entered("1234"), true);

        bankReturns(new AccountData(IBAN_GIRO, "TESTDEFFXXX", "Girokonto", "Girokonto", "EUR", "Erika Mustermann",
                        new BalanceData(new BigDecimal("57.90"), "EUR", null),
                        List.of(booking(TODAY.minusDays(1), "-42.10", "Supermarkt", "Einkauf"),
                                booking(TODAY, "-12.80", "Bäckerei", "Kartenzahlung")),
                        List.of(booking(TODAY, "-5.00", "Kiosk", "Zeitung"))),
                new AccountData(IBAN_TAGESGELD, null, "Tagesgeld", null, "EUR", null, null, null));
        SyncSummary summary = service.synchronize(access.getId(), entered("1234"), true);

        assertThat(summary.accountResults()).containsExactly(
                new SyncSummary.AccountResult(IBAN_GIRO, "Girokonto", false, new BigDecimal("57.90"), "EUR", 1, 1),
                new SyncSummary.AccountResult(IBAN_TAGESGELD, "Tagesgeld", true, null, "EUR", null, 0));
    }

    @Test
    void ergebnisJeKontoOhneBezeichnungMitKontoartOderIbanUndSaldowaehrungDerBank() {
        bankReturns(new AccountData(IBAN_GIRO, null, " ", "Girokonto", null, null,
                        new BalanceData(new BigDecimal("10.00"), "USD", null), null),
                new AccountData(IBAN_TAGESGELD, null, null, null, "EUR", null, null, null));

        SyncSummary summary = service.synchronize(access.getId(), entered("1234"), false);

        assertThat(summary.accountResults()).extracting(SyncSummary.AccountResult::name, SyncSummary.AccountResult::currency)
                .containsExactly(org.assertj.core.groups.Tuple.tuple("Girokonto", "USD"),
                        org.assertj.core.groups.Tuple.tuple(de.bankdesk.domain.Ibans.format(IBAN_TAGESGELD), "EUR"));
    }

    private static AccountData card(String number, String saldo, List<BookingData> bookings) {
        return new AccountData(null, null, "Business Card", "50", "EUR", null,
                new SyncResult.BalanceData(new BigDecimal(saldo), "EUR", null), bookings, List.of(),
                java.util.Set.of("HKKKS", "HKKKU"), number);
    }

    @Test
    void kreditkartenOhneIbanSindGetrennteKontenUndOhneDuplikate() {
        // erfundene Kartennummern
        List<BookingData> bookings = List.of(booking(TODAY.minusDays(2), "-23.90", "Tankstelle", "Kartenzahlung"));
        bankReturns(card("5400000000000001", "-100.00", bookings), card("5400000000000002", "-5.00", List.of()));

        SyncSummary first = service.synchronize(access.getId(), entered("1234"), true);
        SyncSummary second = service.synchronize(access.getId(), entered("1234"), true);

        assertThat(first.newAccounts()).isEqualTo(2);
        assertThat(first.newBookings()).isEqualTo(1);
        assertThat(second.newAccounts()).isZero();
        assertThat(second.newBookings()).isZero();
        List<AccountView> views = accountService.accounts(access.getId());
        assertThat(views).extracting(AccountView::identifier)
                .containsExactlyInAnyOrder("5400000000000001", "5400000000000002");
        assertThat(views).allSatisfy(view -> {
            assertThat(view.iban()).isNull();
            assertThat(view.toString()).endsWith("5400 0000 0000 000" + view.identifier().charAt(15));
        });

        org.mockito.ArgumentCaptor<de.bankdesk.bank.SyncRequest> requests =
                org.mockito.ArgumentCaptor.forClass(de.bankdesk.bank.SyncRequest.class);
        org.mockito.Mockito.verify(connector, org.mockito.Mockito.times(2)).synchronize(any(), any(), requests.capture());
        assertThat(requests.getAllValues().get(1).sinceFor("5400000000000001")).isEqualTo(TODAY.minusDays(2));
    }

    @Test
    void kontoOhneIbanUndNummerWirdUebersprungen() {
        bankReturns(new AccountData(null, null, "?", null, "EUR", null, null, null));

        SyncSummary summary = service.synchronize(access.getId(), entered("1234"), false);

        assertThat(summary.newAccounts()).isZero();
        assertThat(summary.warnings()).anyMatch(w -> w.contains("ohne IBAN und Kontonummer"));
        assertThat(accountRepository.count()).isZero();
    }

    @Test
    void zweiterAbrufAktualisiertSaldoStattKontoDoppeltAnzulegen() {
        bankReturns(giro(new BigDecimal("100.00"), null));
        service.synchronize(access.getId(), entered("1234"), false);

        bankReturns(giro(new BigDecimal("80.00"), null));
        SyncSummary summary = service.synchronize(access.getId(), entered("1234"), false);

        assertThat(summary.newAccounts()).isZero();
        assertThat(accountRepository.count()).isEqualTo(1);
        assertThat(accountService.accounts(access.getId()).getFirst().balance()).isEqualByComparingTo("80.00");
    }

    @Test
    void ohneSaldoBleibtDerBisherigeSaldoErhalten() {
        bankReturns(giro(new BigDecimal("100.00"), null));
        service.synchronize(access.getId(), entered("1234"), false);

        bankReturns(giro(null, null));
        service.synchronize(access.getId(), entered("1234"), false);

        assertThat(accountService.accounts(access.getId()).getFirst().balance()).isEqualByComparingTo("100.00");
    }

    @Test
    void erneuterUmsatzabrufSpeichertKeineDuplikate() {
        List<BookingData> bookings = List.of(
                booking(TODAY.minusDays(3), "-42.10", "Supermarkt", "Einkauf"),
                booking(TODAY.minusDays(1), "3200.00", "Arbeitgeber GmbH", "Gehalt"));
        bankReturns(giro(null, bookings));

        SyncSummary first = service.synchronize(access.getId(), entered("1234"), true);
        SyncSummary second = service.synchronize(access.getId(), entered("1234"), true);

        assertThat(first.newBookings()).isEqualTo(2);
        assertThat(second.newBookings()).isZero();
        assertThat(bookingRepository.count()).isEqualTo(2);
    }

    @Test
    void speichertDenSaldoDerBankJeUmsatzUndZeigtIhnAn() {
        bankReturns(giro(new BigDecimal("3157.90"), List.of(
                booking(TODAY.minusDays(3), "-42.10", "Supermarkt", "Einkauf").withBalanceAfter(new BigDecimal("-42.10")),
                booking(TODAY.minusDays(1), "3200.00", "Arbeitgeber GmbH", "Gehalt")
                        .withBalanceAfter(new BigDecimal("3157.90")))));

        service.synchronize(access.getId(), entered("1234"), true);

        assertThat(bookingRepository.findAll()).extracting(BookingEntry::getBalanceAfter)
                .usingElementComparator(BigDecimal::compareTo)
                .containsExactlyInAnyOrder(new BigDecimal("-42.10"), new BigDecimal("3157.90"));
        List<BookingRow> rows = bookingQueryService.bookings(giroId());
        assertThat(rows).extracting(row -> row.balance().source())
                .containsExactly(RunningBalance.Source.BANK, RunningBalance.Source.BANK);
    }

    @Test
    void erneuterAbrufTraegtDenSaldoNachOhneDuplikate() {
        BookingData purchase = booking(TODAY.minusDays(3), "-42.10", "Supermarkt", "Einkauf");
        bankReturns(giro(null, List.of(purchase)));
        service.synchronize(access.getId(), entered("1234"), true);

        bankReturns(giro(null, List.of(purchase.withBalanceAfter(new BigDecimal("957.90")))));
        SyncSummary second = service.synchronize(access.getId(), entered("1234"), true);

        assertThat(second.newBookings()).isZero();
        assertThat(bookingRepository.findAll()).singleElement()
                .extracting(BookingEntry::getBalanceAfter).isEqualTo(new BigDecimal("957.90"));
    }

    @Test
    void saldoHistorieJeTagErsetztUndAusTagesendstaendenErgaenzt() {
        bankReturns(giro(new BigDecimal("1000.00"), List.of(
                booking(TODAY.minusDays(3), "-10.00", "A", "x").withBalanceAfter(new BigDecimal("990.00")),
                booking(TODAY.minusDays(3), "-20.00", "B", "y").withBalanceAfter(new BigDecimal("970.00")))));
        service.synchronize(access.getId(), entered("1234"), true);

        bankReturns(giro(new BigDecimal("1100.00"), List.of(
                booking(TODAY.minusDays(3), "-10.00", "A", "x").withBalanceAfter(new BigDecimal("990.00")),
                booking(TODAY.minusDays(3), "-20.00", "B", "y").withBalanceAfter(new BigDecimal("970.00")))));
        service.synchronize(access.getId(), entered("1234"), true);

        assertThat(balanceRepository.findByAccountIdOrderByBalanceDateAsc(giroId()))
                .extracting(b -> b.getBalanceDate() + "=" + b.getAmount().toPlainString())
                .containsExactly(TODAY.minusDays(3) + "=970.00", TODAY + "=1100.00");
    }

    @Test
    void verwendungszweckWirdAusDenZeilenAufbereitetOriginalBleibtUndKeineDuplikate() {
        List<String> lines = List.of("EREF+NOTPROVIDED", "SVWZ+Miete Dezember 2026 Wo", "hnung 3", "MREF+M-1");
        BookingData rent = new BookingData(TODAY.minusDays(1), TODAY.minusDays(1), new BigDecimal("-950.00"), "EUR",
                "Hausverwaltung", null, String.join(" ", lines), null, lines);
        bankReturns(giro(null, List.of(rent)));

        service.synchronize(access.getId(), entered("1234"), true);
        SyncSummary second = service.synchronize(access.getId(), entered("1234"), true);

        assertThat(second.newBookings()).isZero();
        assertThat(bookingRepository.findAll()).singleElement().satisfies(b -> {
            assertThat(b.getPurpose()).isEqualTo("EREF+NOTPROVIDED SVWZ+Miete Dezember 2026 Wo hnung 3 MREF+M-1");
            assertThat(b.getPurposeLines()).isEqualTo(String.join("\n", lines));
            assertThat(b.getDisplayPurpose()).isEqualTo("Miete Dezember 2026 Wohnung 3");
            assertThat(b.getMandateRef()).isEqualTo("M-1");
        });
        assertThat(bookingQueryService.bookings(giroId())).singleElement()
                .satisfies(row -> assertThat(row.displayPurpose()).isEqualTo("Miete Dezember 2026 Wohnung 3"));
    }

    @Test
    void sachkontenRegelOrdnetNeueUmsaetzeZuUndErneuterAbrufBleibtOhneDuplikate() {
        LedgerRule rule = new LedgerRule();
        rule.setPosition(1);
        rule.getConditions().add(new de.bankdesk.domain.RuleCondition(RuleField.COUNTERPARTY, RuleOperator.STARTS_WITH, "hausverwaltung"));
        rule.setLedgerAccountNumber("4210");
        ruleRepository.save(rule);
        List<BookingData> bookings = List.of(
                booking(TODAY.minusDays(2), "-950.00", "Hausverwaltung Muster", "Miete"),
                booking(TODAY.minusDays(1), "-42.10", "Supermarkt", "Einkauf"));
        bankReturns(giro(null, bookings));

        service.synchronize(access.getId(), entered("1234"), true);
        SyncSummary second = service.synchronize(access.getId(), entered("1234"), true);

        assertThat(second.newBookings()).isZero();
        assertThat(bookingRepository.findAll())
                .extracting(BookingEntry::getCounterparty, BookingEntry::getLedgerAccountNumber)
                .containsExactlyInAnyOrder(org.assertj.core.groups.Tuple.tuple("Hausverwaltung Muster", "4210"),
                        org.assertj.core.groups.Tuple.tuple("Supermarkt", null));
    }

    @Test
    void erneuterAbrufBehaeltZugeordnetesSachkonto() {
        bankReturns(giro(null, List.of(booking(TODAY.minusDays(1), "-950.00", "Hausverwaltung", "Miete"))));
        service.synchronize(access.getId(), entered("1234"), true);
        var entry = bookingRepository.findAll().getFirst();
        entry.setLedgerAccountNumber("4210");
        bookingRepository.saveAndFlush(entry);

        service.synchronize(access.getId(), entered("1234"), true);

        assertThat(bookingRepository.findAll()).singleElement()
                .extracting(de.bankdesk.domain.BookingEntry::getLedgerAccountNumber).isEqualTo("4210");
    }

    @Test
    void bankabrufUeberspringtTageMitImportiertenUmsaetzen() {
        bankReturns(giro(null, List.of()));
        service.synchronize(access.getId(), entered("1234"), true);
        Account account = accountRepository.findByBankAccessIdAndIban(access.getId(), IBAN_GIRO).orElseThrow();
        de.bankdesk.domain.BookingEntry csv = TestData.booking(account, TODAY.minusDays(3), "-9.99", "csv");
        csv.setSource(de.bankdesk.domain.BookingSource.IMPORT);
        bookingRepository.save(csv);
        bankReturns(giro(null, List.of(booking(TODAY.minusDays(3), "-9.99", "Laden", "Kauf laut Bank"),
                booking(TODAY.minusDays(2), "-1.00", "A", "B"))));

        SyncSummary summary = service.synchronize(access.getId(), entered("1234"), true);

        assertThat(summary.newBookings()).isEqualTo(1);
        assertThat(bookingRepository.findAll()).extracting(de.bankdesk.domain.BookingEntry::getPurpose)
                .containsExactlyInAnyOrder("Testkauf", "B");
    }

    @Test
    void gleicheBuchungenAmSelbenTagWerdenBeideGespeichert() {
        LocalDate day = TODAY.minusDays(2);
        List<BookingData> bookings = List.of(
                booking(day, "-3.50", "Café Bohne", "Kaffee"),
                booking(day, "-3.50", "Café Bohne", "Kaffee"));
        bankReturns(giro(null, bookings));

        assertThat(service.synchronize(access.getId(), entered("1234"), true).newBookings()).isEqualTo(2);
        assertThat(service.synchronize(access.getId(), entered("1234"), true).newBookings()).isZero();
        assertThat(bookingRepository.count()).isEqualTo(2);
    }

    @Test
    void spaeterHinzugekommeneBuchungDesSelbenTagesWirdErgaenzt() {
        LocalDate day = TODAY.minusDays(2);
        bankReturns(giro(null, List.of(booking(day, "-3.50", "Café Bohne", "Kaffee"))));
        service.synchronize(access.getId(), entered("1234"), true);

        bankReturns(giro(null, List.of(
                booking(day, "-3.50", "Café Bohne", "Kaffee"),
                booking(day, "-3.50", "Café Bohne", "Kaffee"),
                booking(day, "-12.00", "Kino", "Ticket"))));
        SyncSummary summary = service.synchronize(access.getId(), entered("1234"), true);

        assertThat(summary.newBookings()).isEqualTo(2);
        assertThat(bookingRepository.count()).isEqualTo(3);
    }

    @Test
    void speichertAlleUmsatzfelder() {
        BookingData data = new BookingData(TODAY.minusDays(1), TODAY, new BigDecimal("-950.00"), "EUR",
                "Hausverwaltung", IBAN_TAGESGELD, "Miete November", "REF-1");
        bankReturns(giro(null, List.of(data)));

        service.synchronize(access.getId(), entered("1234"), true);

        BookingEntry stored = bookingRepository.findAll().getFirst();
        assertThat(stored.getBookingDate()).isEqualTo(TODAY.minusDays(1));
        assertThat(stored.getValueDate()).isEqualTo(TODAY);
        assertThat(stored.getAmount()).isEqualByComparingTo("-950.00");
        assertThat(stored.getCounterparty()).isEqualTo("Hausverwaltung");
        assertThat(stored.getCounterpartyIban()).isEqualTo(IBAN_TAGESGELD);
        assertThat(stored.getPurpose()).isEqualTo("Miete November");
        assertThat(stored.getBankReference()).isEqualTo("REF-1");
        assertThat(stored.getFingerprint()).hasSize(64);
        Account account = accountRepository.findAll().getFirst();
        assertThat(account.getBookingsFetchedAt()).isEqualTo(LocalDateTime.of(2026, 11, 26, 10, 0));
    }

    @Test
    void buchungOhneDatumWirdUebersprungenUndGemeldet() {
        bankReturns(giro(null, List.of(new BookingData(null, null, BigDecimal.ONE, "EUR", "X", null, "Y", null))));

        SyncSummary summary = service.synchronize(access.getId(), entered("1234"), true);

        assertThat(summary.newBookings()).isZero();
        assertThat(summary.warnings()).anyMatch(w -> w.contains("ohne Buchungsdatum"));
    }

    @Test
    void fragtUmsaetzeAbDemLetztenBekanntenBuchungstagAb() {
        bankReturns(giro(null, List.of(booking(TODAY.minusDays(5), "-1.00", "A", "B"))));
        service.synchronize(access.getId(), entered("1234"), true);

        service.synchronize(access.getId(), entered("1234"), true);

        ArgumentCaptor<SyncRequest> request = ArgumentCaptor.forClass(SyncRequest.class);
        verify(connector, org.mockito.Mockito.times(2)).synchronize(any(), any(), request.capture());
        SyncRequest first = request.getAllValues().get(0);
        SyncRequest second = request.getAllValues().get(1);
        assertThat(first.bookings()).isTrue();
        assertThat(first.sinceFor(IBAN_GIRO)).isNull();
        assertThat(second.sinceFor(IBAN_GIRO)).isEqualTo(TODAY.minusDays(5));
        assertThat(accountRepository.findByBankAccessIdAndIban(access.getId(), IBAN_GIRO).orElseThrow()
                .isBookingHistoryComplete()).isTrue();
    }

    @Test
    void holtBeiKontenAusDemNeunzigTageAbrufEinmalAlleUmsaetzeNach() {
        bankReturns(giro(null, List.of(booking(TODAY.minusDays(5), "-1.00", "A", "B"))));
        service.synchronize(access.getId(), entered("1234"), true);
        Account account = accountRepository.findByBankAccessIdAndIban(access.getId(), IBAN_GIRO).orElseThrow();
        account.setBookingHistoryComplete(false);
        accountRepository.save(account);
        bankReturns(giro(null, List.of(booking(TODAY.minusDays(200), "-2.00", "C", "D"),
                booking(TODAY.minusDays(5), "-1.00", "A", "B"))));

        SyncSummary summary = service.synchronize(access.getId(), entered("1234"), true);
        service.synchronize(access.getId(), entered("1234"), true);

        ArgumentCaptor<SyncRequest> request = ArgumentCaptor.forClass(SyncRequest.class);
        verify(connector, org.mockito.Mockito.times(3)).synchronize(any(), any(), request.capture());
        assertThat(request.getAllValues().get(1).sinceFor(IBAN_GIRO)).isNull();
        assertThat(request.getAllValues().get(2).sinceFor(IBAN_GIRO)).isEqualTo(TODAY.minusDays(5));
        assertThat(summary.newBookings()).isEqualTo(1);
        assertThat(bookingRepository.findAll()).hasSize(2);
    }

    @Test
    void gesamteHistorieNeuAnfordernHoltAlleUmsaetzeOhneDuplikate() {
        bankReturns(giro(null, List.of(booking(TODAY.minusDays(5), "-1.00", "A", "B"),
                booking(TODAY.minusDays(5), "-1.00", "A", "B"))));
        service.synchronize(access.getId(), entered("1234"), true);
        Account account = accountRepository.findByBankAccessIdAndIban(access.getId(), IBAN_GIRO).orElseThrow();
        bankReturns(giro(null, List.of(booking(TODAY.minusDays(120), "-2.00", "C", "D"),
                booking(TODAY.minusDays(5), "-1.00", "A", "B"), booking(TODAY.minusDays(5), "-1.00", "A", "B"))));

        service.requestFullHistory(account.getId());
        SyncSummary summary = service.synchronize(access.getId(), entered("1234"), true);
        service.synchronize(access.getId(), entered("1234"), true);

        ArgumentCaptor<SyncRequest> request = ArgumentCaptor.forClass(SyncRequest.class);
        verify(connector, org.mockito.Mockito.times(3)).synchronize(any(), any(), request.capture());
        assertThat(request.getAllValues().get(1).sinceFor(IBAN_GIRO)).isNull();
        assertThat(request.getAllValues().get(2).sinceFor(IBAN_GIRO)).isEqualTo(TODAY.minusDays(5));
        assertThat(summary.newBookings()).isEqualTo(1);
        assertThat(bookingRepository.findAll()).hasSize(3);
        assertThat(accountRepository.findById(account.getId()).orElseThrow().isBookingHistoryComplete()).isTrue();
    }

    @Test
    void kontoOhneUmsaetzeFragtNachVollstaendigemAbrufAbDemAbruftagAb() {
        bankReturns(giro(null, List.of()));
        service.synchronize(access.getId(), entered("1234"), true);

        service.synchronize(access.getId(), entered("1234"), true);

        ArgumentCaptor<SyncRequest> request = ArgumentCaptor.forClass(SyncRequest.class);
        verify(connector, org.mockito.Mockito.times(2)).synchronize(any(), any(), request.capture());
        assertThat(request.getAllValues().get(1).sinceFor(IBAN_GIRO)).isEqualTo(TODAY);
    }

    @Test
    void fehlgeschlagenerUmsatzabrufGiltNichtAlsVollstaendig() {
        bankReturns(giro(null, null));

        service.synchronize(access.getId(), entered("1234"), true);

        assertThat(accountRepository.findByBankAccessIdAndIban(access.getId(), IBAN_GIRO).orElseThrow()
                .isBookingHistoryComplete()).isFalse();
    }

    @Test
    void reichtZugangsdatenAnDieBankWeiterUndUeberschreibtDiePin() {
        access.setTanMethod("942");
        accessRepository.save(access);
        AtomicReference<String> pinAtCall = new AtomicReference<>();
        AtomicReference<BankLogin> login = new AtomicReference<>();
        AtomicReference<BankEndpoint> endpoint = new AtomicReference<>();
        when(connector.synchronize(any(), any(), any())).thenAnswer(inv -> {
            login.set(inv.getArgument(0));
            endpoint.set(inv.getArgument(1));
            pinAtCall.set(new String(login.get().pin()));
            return new SyncResult(List.of(), List.of(), "943");
        });
        char[] pin = "geheim".toCharArray();

        service.synchronize(access.getId(), new PinEntry(pin, false), false);

        assertThat(pinAtCall.get()).isEqualTo("geheim");
        assertThat(pin).containsOnly('\0');
        assertThat(login.get().bankCode()).isEqualTo(TestData.BLZ);
        assertThat(login.get().userId()).isEqualTo("testuser");
        assertThat(login.get().preferredTanMethod()).isEqualTo("942");
        assertThat(endpoint.get().fintsUrl()).isEqualTo("https://fints.example.invalid/fints");
        assertThat(accessRepository.findById(access.getId()).orElseThrow().getTanMethod()).isEqualTo("943");
    }

    @Test
    void pinWirdAuchBeiAbbruchUeberschrieben() {
        when(connector.synchronize(any(), any(), any())).thenThrow(new UserCancelledException());
        char[] pin = "geheim".toCharArray();

        assertThatThrownBy(() -> service.synchronize(access.getId(), new PinEntry(pin, false), true))
                .isInstanceOf(UserCancelledException.class);
        assertThat(pin).containsOnly('\0');
        assertThat(accountRepository.count()).isZero();
    }

    @Test
    void reichtWarnungenDerBankDurch() {
        when(connector.synchronize(any(), any(), any()))
                .thenReturn(new SyncResult(List.of(), List.of("Saldo nicht abrufbar"), null));

        assertThat(service.synchronize(access.getId(), entered("1"), false).warnings())
                .containsExactly("Saldo nicht abrufbar");
    }

    // ---- gespeicherte PIN ----------------------------------------------------------------

    @Test
    void nimmtDieGespeichertePinUndUeberschreibtSie() {
        char[] stored = "gespeichert".toCharArray();
        when(pinStore.load(TestData.BLZ, "testuser")).thenReturn(Optional.of(stored));
        AtomicReference<String> pinAtCall = new AtomicReference<>();
        when(connector.synchronize(any(), any(), any())).thenAnswer(inv -> {
            pinAtCall.set(new String(((BankLogin) inv.getArgument(0)).pin()));
            return new SyncResult(List.of(), List.of(), null);
        });

        service.synchronize(access.getId(), PinEntry.stored(), false);

        assertThat(pinAtCall.get()).isEqualTo("gespeichert");
        assertThat(stored).containsOnly('\0');
        verify(pinStore, never()).save(anyString(), anyString(), any());
    }

    @Test
    void ohneGespeichertePinWirdDieBankNichtAngesprochen() {
        when(pinStore.load(anyString(), anyString())).thenReturn(Optional.empty());

        assertThatThrownBy(() -> service.synchronize(access.getId(), PinEntry.stored(), true))
                .isInstanceOf(PinRequiredException.class);
        verifyNoInteractions(connector);
    }

    @Test
    void speichertEineEingegebenePinNachErfolgWennGewuenscht() {
        when(connector.synchronize(any(), any(), any())).thenReturn(new SyncResult(List.of(), List.of(), null));
        AtomicReference<String> saved = new AtomicReference<>();
        doAnswer(inv -> {
            saved.set(new String((char[]) inv.getArgument(2)));
            return null;
        }).when(pinStore).save(anyString(), anyString(), any());
        char[] pin = "neu".toCharArray();

        service.synchronize(access.getId(), new PinEntry(pin, true), false);

        verify(pinStore).save(eq(TestData.BLZ), eq("testuser"), any());
        assertThat(saved.get()).isEqualTo("neu");
        assertThat(pin).containsOnly('\0');
    }

    @Test
    void ohneHakenWirdDiePinNichtGespeichert() {
        when(connector.synchronize(any(), any(), any())).thenReturn(new SyncResult(List.of(), List.of(), null));

        service.synchronize(access.getId(), entered("neu"), false);

        verify(pinStore, never()).save(anyString(), anyString(), any());
    }

    @Test
    void abgelehnteGespeichertePinWirdGeloeschtUndGemeldet() {
        char[] stored = "alt".toCharArray();
        when(pinStore.load(anyString(), anyString())).thenReturn(Optional.of(stored));
        when(connector.synchronize(any(), any(), any())).thenThrow(new WrongPinException("Bank: PIN falsch."));

        assertThatThrownBy(() -> service.synchronize(access.getId(), PinEntry.stored(), true))
                .isInstanceOf(WrongPinException.class)
                .hasMessageContaining("gespeicherte PIN wurde abgelehnt")
                .hasMessageContaining("Bank: PIN falsch.");
        verify(pinStore).delete(TestData.BLZ, "testuser");
        verify(pinStore, never()).save(anyString(), anyString(), any());
        assertThat(stored).containsOnly('\0');
    }

    @Test
    void abgelehnteEingegebenePinWirdNichtGespeichert() {
        when(connector.synchronize(any(), any(), any())).thenThrow(new WrongPinException("Bank: PIN falsch."));
        char[] pin = "falsch".toCharArray();

        assertThatThrownBy(() -> service.synchronize(access.getId(), new PinEntry(pin, true), true))
                .isInstanceOf(WrongPinException.class)
                .hasMessage("Bank: PIN falsch.");
        verify(pinStore, never()).save(anyString(), anyString(), any());
        assertThat(pin).containsOnly('\0');
    }

    @Test
    void fehlerBeimSpeichernWirdZumHinweis() {
        when(connector.synchronize(any(), any(), any())).thenReturn(new SyncResult(List.of(), List.of(), null));
        doThrow(new IllegalStateException("Die PIN ließ sich nicht im Schlüsselbund speichern."))
                .when(pinStore).save(anyString(), anyString(), any());

        SyncSummary summary = service.synchronize(access.getId(), new PinEntry("neu".toCharArray(), true), false);

        assertThat(summary.warnings()).singleElement().asString()
                .contains("nicht im Schlüsselbund speichern").contains("wieder abgefragt");
    }

    // ---- Vormerkungen ---------------------------------------------------------------------

    @Test
    void vormerkungenWerdenAngezeigtAberNichtGespeichert() {
        bankReturns(giroWithPending(List.of(booking(TODAY.minusDays(2), "-42.10", "Supermarkt", "Einkauf")),
                List.of(booking(TODAY, "-12.80", "Bäckerei", "Kartenzahlung"))));

        SyncSummary summary = service.synchronize(access.getId(), entered("1234"), true);

        assertThat(summary.newBookings()).isEqualTo(1);
        assertThat(bookingRepository.count()).isEqualTo(1);
        List<BookingRow> rows = bookingQueryService.bookings(giroId());
        assertThat(rows).extracting(BookingRow::purpose).containsExactly("Kartenzahlung", "Einkauf");
        assertThat(rows).extracting(BookingRow::pending).containsExactly(true, false);
        assertThat(rows.getFirst().id()).isZero();
    }

    @Test
    void neuerAbrufErsetztDieVormerkungen() {
        bankReturns(giroWithPending(List.of(), List.of(booking(TODAY, "-12.80", "Bäckerei", "Kartenzahlung"))));
        service.synchronize(access.getId(), entered("1234"), true);

        // Die Vormerkung ist inzwischen gebucht: sie kommt als Umsatz, nicht mehr als Vormerkung
        bankReturns(giroWithPending(List.of(booking(TODAY, "-12.80", "Bäckerei", "Kartenzahlung")), List.of()));
        service.synchronize(access.getId(), entered("1234"), true);

        assertThat(pendingBookings.rows(giroId())).isEmpty();
        assertThat(bookingQueryService.bookings(giroId())).singleElement()
                .satisfies(row -> assertThat(row.pending()).isFalse());
        assertThat(bookingRepository.count()).isEqualTo(1);
    }

    @Test
    void abrufOhneUmsaetzeLaesstVormerkungenStehen() {
        bankReturns(giroWithPending(List.of(), List.of(booking(TODAY, "-12.80", "Bäckerei", "Kartenzahlung"))));
        service.synchronize(access.getId(), entered("1234"), true);

        bankReturns(giro(new BigDecimal("100.00"), null));
        service.synchronize(access.getId(), entered("1234"), false);

        assertThat(pendingBookings.rows(giroId())).singleElement()
                .satisfies(row -> assertThat(row.purpose()).isEqualTo("Kartenzahlung"));
    }

    @Test
    void vormerkungOhneWaehrungBekommtDieDesKontos() {
        bankReturns(giroWithPending(List.of(), List.of(
                new BookingData(TODAY, null, new BigDecimal("-5.00"), null, "Kiosk", null, "Zeitung", null),
                new BookingData(TODAY, null, null, "EUR", "Ohne Betrag", null, null, null))));

        service.synchronize(access.getId(), entered("1234"), true);

        assertThat(pendingBookings.rows(giroId())).singleElement()
                .satisfies(row -> assertThat(row.currency()).isEqualTo("EUR"));
    }
}
