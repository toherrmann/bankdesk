package de.bankdesk.service;

import de.bankdesk.TestData;
import de.bankdesk.bank.AccountOrders;
import de.bankdesk.bank.BankConnector;
import de.bankdesk.bank.BankJobs;
import de.bankdesk.bank.OrderResult;
import de.bankdesk.bank.OrdersResult;
import de.bankdesk.bank.Schedule;
import de.bankdesk.bank.ScheduledTransferData;
import de.bankdesk.bank.StandingOrderData;
import de.bankdesk.bank.StandingOrderOrder;
import de.bankdesk.bank.UserCancelledException;
import de.bankdesk.domain.AccessType;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.domain.Transfer;
import de.bankdesk.domain.TransferKind;
import de.bankdesk.domain.TransferStatus;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.BankAccessRepository;
import de.bankdesk.repo.ScheduledTransferRepository;
import de.bankdesk.repo.StandingOrderRepository;
import de.bankdesk.repo.TransferRepository;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.mockito.ArgumentCaptor;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.data.jpa.test.autoconfigure.DataJpaTest;
import org.springframework.context.annotation.Import;
import org.springframework.test.context.bean.override.mockito.MockitoBean;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Optional;

import static de.bankdesk.TestData.IBAN_GIRO;
import static de.bankdesk.TestData.IBAN_TAGESGELD;
import static de.bankdesk.service.FixedClockConfig.TODAY;
import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@DataJpaTest
@Import({StandingOrderService.class, PinService.class, FixedClockConfig.class})
class StandingOrderServiceTest {

    private static final String RECIPIENT_IBAN = "DE89 3704 0044 0532 0130 00";
    private static final Schedule MONTHLY_FIRST = new Schedule(Schedule.Unit.MONTHLY, 1, 1);

    @Autowired private StandingOrderService service;
    @Autowired private BankAccessRepository accessRepository;
    @Autowired private AccountRepository accountRepository;
    @Autowired private StandingOrderRepository standingOrderRepository;
    @Autowired private ScheduledTransferRepository scheduledTransferRepository;
    @Autowired private TransferRepository transferRepository;
    @MockitoBean private BankConnector connector;
    @MockitoBean private PinStore pinStore;

    private Account giro;
    private Account savings;

    @BeforeEach
    void setUp() {
        BankAccess access = accessRepository.save(TestData.access("Testbank"));
        Account account = TestData.account(access, IBAN_GIRO, "Girokonto");
        account.setOwnerName("Erika Mustermann");
        giro = accountRepository.save(account);
        Account other = TestData.account(access, IBAN_TAGESGELD, "Tagesgeld");
        other.setAllowedJobs(String.join(",", BankJobs.BALANCE, BankJobs.BOOKINGS, BankJobs.TRANSFER));
        savings = accountRepository.save(other);
    }

    private static PinEntry pin() {
        return new PinEntry("geheim".toCharArray(), false);
    }

    private static StandingOrderData order(String orderId, String name, String amount, Schedule schedule) {
        return new StandingOrderData(orderId, name, "DE89370400440532013000", null, new BigDecimal(amount), "EUR",
                "Miete", LocalDate.of(2025, 1, 1), schedule, null, TODAY.plusDays(5), true, true);
    }

    private static ScheduledTransferData scheduled(String orderId) {
        return new ScheduledTransferData(orderId, "Stadtwerke", "DE89370400440532013000", null,
                new BigDecimal("120.50"), "EUR", "Abrechnung", TODAY.plusDays(10), true);
    }

    private StandingOrderForm form(Long standingOrderId, LocalDate first, Schedule.Unit unit, int interval, int day,
                                   LocalDate last) {
        return new StandingOrderForm(giro.getId(), standingOrderId, "Max Mustermann", RECIPIENT_IBAN, "", "850,00",
                "Miete", first, unit, interval, day, last);
    }

    private StandingOrderForm validForm() {
        return form(null, TODAY.plusDays(5), Schedule.Unit.MONTHLY, 1, 1, null);
    }

    private void fetchTwoOrders() {
        when(connector.fetchOrders(any(), any(), eq(IBAN_GIRO))).thenReturn(new OrdersResult(
                List.of(order("DA1", "Hausverwaltung", "850.00", MONTHLY_FIRST),
                        order("DA2", "Sparkonto", "100.00",
                                new Schedule(Schedule.Unit.MONTHLY, 1, Schedule.LAST_DAY_OF_MONTH))),
                List.of(scheduled("TU1")), List.of("Daueraufträge: 3010 Keine weiteren Einträge"), "921"));
        service.fetch(giro.getId(), pin());
    }

    // ---- Abruf ----------------------------------------------------------------------------

    @Test
    void alleKontenDesZugangsInEinemAufruf() {
        Account business = accountRepository.save(TestData.account(giro.getBankAccess(),
                "DE84123456780000654321", "Geschäft"));
        fetchTwoOrders(); // Bestand des Girokontos, bleibt beim Fehler unten erhalten
        when(connector.fetchOrders(any(), any(), anyList())).thenAnswer(call -> {
            List<String> ibans = call.getArgument(2);
            return ibans.stream().map(iban -> iban.equals(business.getIban())
                    ? AccountOrders.ok(iban, new OrdersResult(List.of(order("DB1", "Verein", "10.00",
                    MONTHLY_FIRST)), List.of(), List.of(), "921"))
                    : AccountOrders.failed(iban, "Bank meldet 9010")).toList();
        });

        AccessFetchOutcome<OrdersFetchOutcome> outcome = service.fetchAll(giro.getBankAccess().getId(), pin());

        ArgumentCaptor<List<String>> sent = ArgumentCaptor.captor();
        verify(connector).fetchOrders(any(), any(), sent.capture());
        // Tagesgeld erlaubt keine Daueraufträge und wird nicht angefragt
        assertThat(sent.getValue()).containsExactlyInAnyOrder(IBAN_GIRO, business.getIban());
        assertThat(outcome.failures()).isEqualTo(1);
        assertThat(service.orders(business.getId()).orElseThrow().standingOrders())
                .extracting(StandingOrderRow::orderId).containsExactly("DB1");
        assertThat(service.orders(giro.getId()).orElseThrow().standingOrders())
                .extracting(StandingOrderRow::orderId).containsExactly("DA1", "DA2");
    }

    @Test
    void abrufSpeichertBestandUndStand() {
        fetchTwoOrders();

        OrdersView view = service.orders(giro.getId()).orElseThrow();
        assertThat(view.fetchedAt()).isNotNull();
        assertThat(view.standingOrders()).extracting(StandingOrderRow::orderId).containsExactly("DA1", "DA2");
        assertThat(view.standingOrders().get(1).schedule().describe()).isEqualTo("monatlich am Monatsletzten");
        assertThat(view.scheduledTransfers()).extracting(ScheduledTransferRow::orderId).containsExactly("TU1");
    }

    @Test
    void erneuterAbrufErsetztDenBestandOhneDuplikate() {
        fetchTwoOrders();
        when(connector.fetchOrders(any(), any(), eq(IBAN_GIRO))).thenReturn(new OrdersResult(
                List.of(order("DA1", "Hausverwaltung", "900.00", MONTHLY_FIRST)), List.of(), List.of(), null));

        OrdersFetchOutcome outcome = service.fetch(giro.getId(), pin());

        assertThat(outcome.standingOrders()).isEqualTo(1);
        assertThat(outcome.scheduledTransfers()).isZero();
        assertThat(standingOrderRepository.findByAccountIdOrderByRecipientNameAscIdAsc(giro.getId()))
                .singleElement().satisfies(o -> assertThat(o.getAmount()).isEqualByComparingTo("900.00"));
        assertThat(scheduledTransferRepository.findByAccountIdOrderByExecutionDateAscIdAsc(giro.getId())).isEmpty();
    }

    @Test
    void ohneErlaubnisFuerEineListeBleibtDerAlteStand() {
        fetchTwoOrders();
        when(connector.fetchOrders(any(), any(), eq(IBAN_GIRO))).thenReturn(
                new OrdersResult(List.of(), null, List.of(), null));

        OrdersFetchOutcome outcome = service.fetch(giro.getId(), pin());

        assertThat(outcome.scheduledTransfers()).isEqualTo(-1);
        assertThat(standingOrderRepository.findByAccountIdOrderByRecipientNameAscIdAsc(giro.getId())).isEmpty();
        assertThat(scheduledTransferRepository.findByAccountIdOrderByExecutionDateAscIdAsc(giro.getId())).hasSize(1);
    }

    @Test
    void abrufNurFuerKontenMitErlaubnis() {
        assertThatThrownBy(() -> service.fetch(savings.getId(), pin()))
                .hasMessage(StandingOrderService.NO_ORDERS);
        verifyNoInteractions(connector);
        assertThat(service.accounts()).extracting(AccountView::id).containsExactly(giro.getId());
    }

    @Test
    void psd2ZugaengeHabenKeineDauerauftraege() {
        BankAccess psd2 = TestData.access("PSD2-Bank");
        psd2.setAccessType(AccessType.PSD2);
        psd2 = accessRepository.save(psd2);
        Account account = accountRepository.save(TestData.account(psd2, "DE02120300000000202051", "Giro"));

        assertThat(service.accounts()).extracting(AccountView::id).doesNotContain(account.getId());
        assertThatThrownBy(() -> service.fetch(account.getId(), pin())).hasMessage(StandingOrderService.NO_ORDERS);
    }

    // ---- Prüfung -----------------------------------------------------------------------------

    @Test
    void bereitetGueltigenDauerauftragVor() {
        StandingOrderPreview preview = service.prepare(validForm());

        assertThat(preview.isEdit()).isFalse();
        assertThat(preview.sourceIban()).isEqualTo(IBAN_GIRO);
        assertThat(preview.ownerName()).isEqualTo("Erika Mustermann");
        assertThat(preview.recipientIban()).isEqualTo("DE89370400440532013000");
        assertThat(preview.amount()).isEqualByComparingTo("850.00");
        assertThat(preview.schedule()).isEqualTo(MONTHLY_FIRST);
    }

    @Test
    void meldetAlleFehlerDesTurnusGemeinsam() {
        assertThatThrownBy(() -> service.prepare(
                form(null, TODAY, Schedule.Unit.MONTHLY, 13, 31, TODAY.minusDays(1))))
                .isInstanceOf(ValidationException.class)
                .satisfies(e -> assertThat(((ValidationException) e).errors()).containsExactly(
                        "Die erste Ausführung muss in der Zukunft liegen.",
                        "Der Turnus muss zwischen 1 und 12 Monaten liegen.",
                        "Der Ausführungstag muss zwischen 1 und 30 liegen oder der Monatsletzte sein.",
                        "Die letzte Ausführung darf nicht vor der ersten liegen."));
    }

    @Test
    void woechentlichBrauchtEinenWochentag() {
        assertThatThrownBy(() -> service.prepare(form(null, TODAY.plusDays(1), Schedule.Unit.WEEKLY, 1, 8, null)))
                .isInstanceOf(ValidationException.class)
                .satisfies(e -> assertThat(((ValidationException) e).errors())
                        .containsExactly("Bitte einen Wochentag wählen."));
        assertThat(service.prepare(form(null, TODAY.plusDays(1), Schedule.Unit.WEEKLY, 2, 5, null)).schedule()
                .describe()).isEqualTo("alle 2 Wochen am Freitag");
    }

    @Test
    void pruefungenDerUeberweisungGeltenAuch() {
        StandingOrderForm invalid = new StandingOrderForm(giro.getId(), null, " ", "DE00 1234", "XYZ", "0", "",
                TODAY.plusDays(1), Schedule.Unit.MONTHLY, 1, 1, null);
        assertThatThrownBy(() -> service.prepare(invalid))
                .isInstanceOf(ValidationException.class)
                .satisfies(e -> assertThat(((ValidationException) e).errors()).contains(
                        "Bitte den Namen des Empfängers eingeben.",
                        "Die IBAN ist ungültig (Länge oder Prüfziffer stimmt nicht).",
                        "Die BIC ist ungültig (8 oder 11 Zeichen).",
                        "Der Betrag muss größer als 0 sein."));
    }

    @Test
    void neuerDauerauftragNurMitErlaubnisDerBank() {
        giro.setAllowedJobs(String.join(",", BankJobs.TRANSFER, BankJobs.STANDING_ORDERS));
        accountRepository.save(giro);

        assertThatThrownBy(() -> service.prepare(validForm()))
                .isInstanceOf(ValidationException.class)
                .satisfies(e -> assertThat(((ValidationException) e).errors())
                        .containsExactly("Für dieses Konto erlaubt die Bank keine neuen Daueraufträge per FinTS."));
    }

    @Test
    void aendernDarfDieVergangeneErsteAusfuehrungBehalten() {
        fetchTwoOrders();
        StandingOrderRow existing = service.orders(giro.getId()).orElseThrow().standingOrders().get(0);

        StandingOrderPreview preview = service.prepare(
                form(existing.id(), existing.firstDate(), Schedule.Unit.MONTHLY, 3, 15, null));

        assertThat(preview.isEdit()).isTrue();
        assertThat(preview.orderId()).isEqualTo("DA1");
        assertThat(preview.firstDate()).isEqualTo(LocalDate.of(2025, 1, 1));
    }

    // ---- Senden ------------------------------------------------------------------------------

    @Test
    void neuerDauerauftragWirdGesendetProtokolliertUndGespeichert() {
        when(connector.submitStandingOrder(any(), any(), any()))
                .thenReturn(new OrderResult("0020 Auftrag ausgeführt.", "DA9", "921"));

        OrderOutcome outcome = service.execute(service.prepare(validForm()), pin());

        ArgumentCaptor<StandingOrderOrder> sent = ArgumentCaptor.forClass(StandingOrderOrder.class);
        verify(connector).submitStandingOrder(any(), any(), sent.capture());
        assertThat(sent.getValue().sourceIban()).isEqualTo(IBAN_GIRO);
        assertThat(sent.getValue().data().orderId()).isNull();
        assertThat(sent.getValue().data().schedule()).isEqualTo(MONTHLY_FIRST);

        Transfer protocol = transferRepository.findById(outcome.transferId()).orElseThrow();
        assertThat(protocol.getKind()).isEqualTo(TransferKind.DAUERAUFTRAG_NEU);
        assertThat(protocol.getStatus()).isEqualTo(TransferStatus.GESENDET);
        assertThat(protocol.getSchedule()).isEqualTo("monatlich am 1.");
        assertThat(protocol.getExecutionDate()).isEqualTo(TODAY.plusDays(5));

        assertThat(service.orders(giro.getId()).orElseThrow().standingOrders()).singleElement().satisfies(row -> {
            assertThat(row.orderId()).isEqualTo("DA9");
            assertThat(row.nextDate()).isEqualTo(TODAY.plusDays(5));
        });
    }

    @Test
    void aendernSendetDieAuftragsnummerUndAktualisiertDenBestand() {
        fetchTwoOrders();
        StandingOrderRow existing = service.orders(giro.getId()).orElseThrow().standingOrders().get(0);
        when(connector.submitStandingOrder(any(), any(), any())).thenReturn(new OrderResult("ok", null, null));

        OrderOutcome outcome = service.execute(service.prepare(
                form(existing.id(), existing.firstDate(), Schedule.Unit.MONTHLY, 1, 15, null)), pin());

        ArgumentCaptor<StandingOrderOrder> sent = ArgumentCaptor.forClass(StandingOrderOrder.class);
        verify(connector).submitStandingOrder(any(), any(), sent.capture());
        assertThat(sent.getValue().data().orderId()).isEqualTo("DA1");
        assertThat(transferRepository.findById(outcome.transferId()).orElseThrow().getKind())
                .isEqualTo(TransferKind.DAUERAUFTRAG_AENDERN);
        List<StandingOrderRow> rows = service.orders(giro.getId()).orElseThrow().standingOrders();
        assertThat(rows).hasSize(2);
        assertThat(rows).filteredOn(row -> row.id() == existing.id()).singleElement()
                .satisfies(row -> {
                    assertThat(row.orderId()).isEqualTo("DA1");
                    assertThat(row.schedule().executionDay()).isEqualTo(15);
                    assertThat(row.recipientName()).isEqualTo("Max Mustermann");
                });
    }

    @Test
    void abbruchStehtImProtokollUndAendertNichts() {
        when(connector.submitStandingOrder(any(), any(), any())).thenThrow(new UserCancelledException());

        assertThatThrownBy(() -> service.execute(service.prepare(validForm()), pin()))
                .isInstanceOf(UserCancelledException.class);

        assertThat(transferRepository.findAll()).singleElement()
                .satisfies(t -> assertThat(t.getStatus()).isEqualTo(TransferStatus.ABGEBROCHEN));
        assertThat(service.orders(giro.getId()).orElseThrow().standingOrders()).isEmpty();
    }

    @Test
    void ablehnungDerBankStehtImProtokoll() {
        when(connector.submitStandingOrder(any(), any(), any()))
                .thenThrow(new IllegalStateException("Dauerauftrag nicht angelegt: 9210 Turnus ungültig"));

        assertThatThrownBy(() -> service.execute(service.prepare(validForm()), pin()))
                .hasMessageContaining("9210");

        assertThat(transferRepository.findAll()).singleElement().satisfies(t -> {
            assertThat(t.getStatus()).isEqualTo(TransferStatus.FEHLGESCHLAGEN);
            assertThat(t.getBankMessage()).contains("9210");
        });
    }

    @Test
    void loeschenSendetAlleDatenUndEntferntDenAuftrag() {
        fetchTwoOrders();
        StandingOrderRow existing = service.orders(giro.getId()).orElseThrow().standingOrders().get(1);
        when(connector.deleteStandingOrder(any(), any(), any())).thenReturn(new OrderResult("ok", null, null));

        OrderOutcome outcome = service.deleteStandingOrder(existing.id(), pin());

        ArgumentCaptor<StandingOrderOrder> sent = ArgumentCaptor.forClass(StandingOrderOrder.class);
        verify(connector).deleteStandingOrder(any(), any(), sent.capture());
        assertThat(sent.getValue().data().orderId()).isEqualTo("DA2");
        assertThat(sent.getValue().data().schedule().executionDay()).isEqualTo(Schedule.LAST_DAY_OF_MONTH);
        assertThat(sent.getValue().data().firstDate()).isEqualTo(LocalDate.of(2025, 1, 1));
        assertThat(transferRepository.findById(outcome.transferId()).orElseThrow().getKind())
                .isEqualTo(TransferKind.DAUERAUFTRAG_LOESCHEN);
        assertThat(service.orders(giro.getId()).orElseThrow().standingOrders())
                .extracting(StandingOrderRow::orderId).containsExactly("DA1");
    }

    @Test
    void loeschenOhneErlaubnisWirdNichtGesendet() {
        fetchTwoOrders();
        giro.setAllowedJobs(String.join(",", BankJobs.STANDING_ORDERS));
        accountRepository.save(giro);
        long id = service.orders(giro.getId()).orElseThrow().standingOrders().get(0).id();

        assertThatThrownBy(() -> service.deleteStandingOrder(id, pin()))
                .hasMessage("Die Bank erlaubt nicht, diesen Dauerauftrag zu löschen.");

        assertThat(service.orders(giro.getId()).orElseThrow().standingOrders()).hasSize(2);
        assertThat(transferRepository.findAll()).singleElement()
                .satisfies(t -> assertThat(t.getStatus()).isEqualTo(TransferStatus.FEHLGESCHLAGEN));
    }

    @Test
    void terminueberweisungLoeschen() {
        fetchTwoOrders();
        ScheduledTransferRow existing = service.orders(giro.getId()).orElseThrow().scheduledTransfers().get(0);
        when(connector.deleteScheduledTransfer(any(), any(), eq(IBAN_GIRO), eq("Erika Mustermann"), any()))
                .thenReturn(new OrderResult("ok", null, null));

        OrderOutcome outcome = service.deleteScheduledTransfer(existing.id(), pin());

        ArgumentCaptor<ScheduledTransferData> sent = ArgumentCaptor.forClass(ScheduledTransferData.class);
        verify(connector).deleteScheduledTransfer(any(), any(), any(), any(), sent.capture());
        assertThat(sent.getValue().orderId()).isEqualTo("TU1");
        assertThat(sent.getValue().executionDate()).isEqualTo(TODAY.plusDays(10));
        Transfer protocol = transferRepository.findById(outcome.transferId()).orElseThrow();
        assertThat(protocol.getKind()).isEqualTo(TransferKind.TERMINUEBERWEISUNG_LOESCHEN);
        assertThat(service.orders(giro.getId()).orElseThrow().scheduledTransfers()).isEmpty();
    }

    @Test
    void unbekanntesKontoLiefertKeinenBestand() {
        assertThat(service.orders(-1)).isEqualTo(Optional.empty());
    }
}
