package de.bankdesk.bank.mock;

import de.bankdesk.bank.BankEndpoint;
import de.bankdesk.bank.BankInteraction;
import de.bankdesk.bank.BankJobs;
import de.bankdesk.bank.BankLogin;
import de.bankdesk.bank.PayeeCheck;
import de.bankdesk.bank.TanContext;
import de.bankdesk.bank.SyncRequest;
import de.bankdesk.bank.SyncResult;
import de.bankdesk.bank.SyncResult.AccountData;
import de.bankdesk.bank.SyncResult.BookingData;
import de.bankdesk.bank.TransferOrder;
import de.bankdesk.bank.UserCancelledException;
import de.bankdesk.bank.WrongPinException;
import de.bankdesk.domain.Ibans;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class MockBankConnectorTest {

    private static final ZoneId ZONE = ZoneId.of("Europe/Berlin");
    private static final LocalDate TODAY = LocalDate.of(2026, 11, 26);
    private static final Clock CLOCK = Clock.fixed(TODAY.atTime(10, 0).atZone(ZONE).toInstant(), ZONE);
    private static final BankEndpoint ENDPOINT = new BankEndpoint("https://mock.invalid");

    /** Scriptbare Benutzer-Interaktion: zeichnet Abfragen auf und liefert vorgegebene Antworten. */
    static final class ScriptedInteraction implements BankInteraction {
        final List<String> tanRequests = new ArrayList<>();
        final List<PayeeCheck> payeeChecks = new ArrayList<>();
        Optional<String> tan = Optional.of("123456");
        boolean confirmPayee = true;

        @Override public Optional<Choice> choose(TanContext context, String title, String message, List<Choice> options) {
            return Optional.of(options.getFirst());
        }
        @Override public Optional<String> askTan(TanContext context, String challenge) {
            tanRequests.add(challenge);
            return tan;
        }
        @Override public Optional<String> askPhotoTan(TanContext context, String challenge, byte[] image) {
            return askTan(context, challenge);
        }
        @Override public boolean confirmPayee(PayeeCheck check) {
            payeeChecks.add(check);
            return confirmPayee;
        }
        @Override public boolean confirmDecoupled(TanContext context, String message) {
            return true;
        }
    }

    private final ScriptedInteraction interaction = new ScriptedInteraction();
    private final MockBankConnector connector = new MockBankConnector(interaction, CLOCK, 0);

    private static BankLogin login() {
        return new BankLogin("12345678", "kunde", "1234".toCharArray(), null);
    }

    @Test
    void liefertFreigabenJeKontoNurDasGirokontoKannEchtzeit() {
        List<SyncResult.AccountData> accounts = connector.synchronize(login(), ENDPOINT,
                SyncRequest.accountsAndBalances()).accounts();

        assertThat(accounts.get(0).allowedJobs()).contains(BankJobs.TRANSFER, BankJobs.INSTANT_TRANSFER);
        assertThat(accounts.get(1).allowedJobs()).doesNotContain(BankJobs.TRANSFER, BankJobs.INSTANT_TRANSFER);
    }

    @Test
    void liefertZweiKontenMitGueltigerIbanEineKreditkarteUndEinDepot() {
        SyncResult result = connector.synchronize(login(), ENDPOINT, SyncRequest.accountsAndBalances());

        assertThat(result.accounts()).hasSize(4);
        assertThat(result.accounts()).allSatisfy(a -> {
            assertThat(a.balance()).isNotNull();
            assertThat(a.bookings()).isNull();
        });
        assertThat(result.accounts()).extracting(AccountData::name)
                .containsExactly("Girokonto", "Tagesgeld", "Mock Business Card", "Mock Depot");
        assertThat(result.accounts().subList(0, 2)).allSatisfy(a -> assertThat(Ibans.isValid(a.iban())).isTrue());
        AccountData card = result.accounts().get(2);
        assertThat(card.iban()).isNull();
        assertThat(card.accountNumber()).hasSize(16).startsWith("5400");
        assertThat(card.key()).isEqualTo(card.accountNumber());
        assertThat(card.allowedJobs()).containsExactlyInAnyOrder("HKKKS", "HKKKU");
    }

    @Test
    void kontenSindJeZugangStabil() {
        List<String> first = connector.synchronize(login(), ENDPOINT, SyncRequest.accountsAndBalances())
                .accounts().stream().map(AccountData::key).toList();
        List<String> second = connector.synchronize(login(), ENDPOINT, SyncRequest.accountsAndBalances())
                .accounts().stream().map(AccountData::key).toList();
        List<String> other = connector.synchronize(new BankLogin("12345678", "anderer", "1".toCharArray(), null),
                ENDPOINT, SyncRequest.accountsAndBalances()).accounts().stream().map(AccountData::key).toList();

        assertThat(first).isEqualTo(second).doesNotContainAnyElementsOf(other);
    }

    @Test
    void umsaetzeRespektierenDasStartdatumUndSindWiederholbar() {
        SyncRequest request = SyncRequest.withBookings(Map.of(), TODAY.minusDays(30));

        SyncResult first = connector.synchronize(login(), ENDPOINT, request);
        SyncResult second = connector.synchronize(login(), ENDPOINT, request);

        List<BookingData> bookings = first.accounts().getFirst().bookings();
        assertThat(bookings).isNotEmpty();
        assertThat(bookings).allSatisfy(b -> assertThat(b.bookingDate()).isBetween(TODAY.minusDays(30), TODAY));
        assertThat(second.accounts().getFirst().bookings()).isEqualTo(bookings);
        assertThat(interaction.tanRequests).isEmpty();
    }

    @Test
    void saldenPassenZumKontosaldoUndTagesgeldHatEineLuecke() {
        SyncResult result = connector.synchronize(login(), ENDPOINT,
                SyncRequest.withBookings(Map.of(), TODAY.minusDays(120)));
        AccountData giro = result.accounts().get(0);
        AccountData savings = result.accounts().get(1);

        assertThat(giro.bookings().getLast().balanceAfter()).isEqualByComparingTo(giro.balance().amount());
        for (int i = 1; i < giro.bookings().size(); i++) {
            assertThat(giro.bookings().get(i).balanceAfter()).isEqualByComparingTo(
                    giro.bookings().get(i - 1).balanceAfter().add(giro.bookings().get(i).amount()));
        }
        long gaps = java.util.stream.IntStream.range(1, savings.bookings().size())
                .filter(i -> savings.bookings().get(i).balanceAfter().compareTo(
                        savings.bookings().get(i - 1).balanceAfter().add(savings.bookings().get(i).amount())) != 0)
                .count();
        assertThat(gaps).isEqualTo(1);
    }

    @Test
    void enthaeltIdentischeBuchungenAmSelbenTag() {
        List<BookingData> bookings = connector.synchronize(login(), ENDPOINT,
                SyncRequest.withBookings(Map.of(), TODAY.minusDays(89))).accounts().getFirst().bookings();

        // Ohne Saldo verglichen: der Saldo nach der Buchung unterscheidet sich auch bei gleichen Buchungen
        assertThat(bookings.stream().map(b -> b.withBalanceAfter(null)).distinct().count())
                .isLessThan(bookings.size());
    }

    @Test
    void verlangtTanFuerUmsaetzeAelterAls90Tage() {
        connector.synchronize(login(), ENDPOINT, SyncRequest.withBookings(Map.of(), TODAY.minusDays(120)));
        assertThat(interaction.tanRequests).hasSize(1);

        interaction.tan = Optional.empty();
        assertThatThrownBy(() -> connector.synchronize(login(), ENDPOINT,
                SyncRequest.withBookings(Map.of(), TODAY.minusDays(120))))
                .isInstanceOf(UserCancelledException.class);
    }

    @Test
    void ohneStartdatumKommenAlleUmsaetzeMitTan() {
        List<BookingData> bookings = connector.synchronize(login(), ENDPOINT, SyncRequest.withBookings(Map.of()))
                .accounts().getFirst().bookings();

        assertThat(bookings).anyMatch(b -> b.bookingDate().isBefore(TODAY.minusDays(365)));
        assertThat(interaction.tanRequests).hasSize(1);
    }

    @Test
    void lehntPinFalschAb() {
        BankLogin wrong = new BankLogin("12345678", "kunde", "falsch".toCharArray(), null);
        assertThatThrownBy(() -> connector.synchronize(wrong, ENDPOINT, SyncRequest.accountsAndBalances()))
                .isInstanceOf(WrongPinException.class)
                .hasMessageContaining("PIN");
        assertThatThrownBy(() -> connector.transfer(wrong, ENDPOINT, order("Max", "DE89370400440532013000")))
                .isInstanceOf(WrongPinException.class);
        assertThat(interaction.tanRequests).isEmpty();
    }

    private static TransferOrder order(String name, String iban) {
        return new TransferOrder("DE40123456780000123456", "Erika Mustermann", name, iban, null,
                new BigDecimal("10.00"), "EUR", "Test", null);
    }

    @Test
    void ueberweisungVerlangtTan() {
        connector.transfer(login(), ENDPOINT, order("Erika Musterfrau", "DE89370400440532013000"));

        assertThat(interaction.tanRequests).singleElement().asString().contains("10,00");
        assertThat(interaction.payeeChecks).isEmpty();
    }

    @Test
    void namensabweichungWirdZurBestaetigungVorgelegt() {
        connector.transfer(login(), ENDPOINT, order("M. Mustermann", MockBankConnector.KNOWN_PAYEE_IBAN));

        assertThat(interaction.payeeChecks).singleElement().satisfies(check -> {
            assertThat(check.items()).singleElement().satisfies(item -> {
                assertThat(item.status()).isEqualTo(PayeeCheck.Status.CLOSE_MATCH);
                assertThat(item.nameAtBank()).isEqualTo(MockBankConnector.KNOWN_PAYEE_NAME);
            });
        });
        assertThat(interaction.tanRequests).hasSize(1);
    }

    @Test
    void abgelehnteEmpfaengerpruefungBrichtVorDerTanAb() {
        interaction.confirmPayee = false;

        assertThatThrownBy(() -> connector.transfer(login(), ENDPOINT,
                order("Falscher Name", MockBankConnector.KNOWN_PAYEE_IBAN)))
                .isInstanceOf(UserCancelledException.class);
        assertThat(interaction.tanRequests).isEmpty();
    }

    @Test
    void passenderNameLoestKeineRueckfrageAus() {
        connector.transfer(login(), ENDPOINT, order(MockBankConnector.KNOWN_PAYEE_NAME, MockBankConnector.KNOWN_PAYEE_IBAN));

        assertThat(interaction.payeeChecks).isEmpty();
    }

    // ---- Daueraufträge und Terminüberweisungen ---------------------------------------------

    private String giroIban() {
        return connector.synchronize(login(), ENDPOINT, SyncRequest.accountsAndBalances()).accounts().get(0).iban();
    }

    @Test
    void dauerauftragAnlegenAendernLoeschen() {
        String giro = giroIban();
        de.bankdesk.bank.OrdersResult start = connector.fetchOrders(login(), ENDPOINT, giro);
        assertThat(start.standingOrders()).hasSize(2);
        assertThat(start.scheduledTransfers()).hasSize(1);
        assertThat(interaction.tanRequests).as("Abruf ohne TAN").isEmpty();

        de.bankdesk.bank.Schedule schedule = new de.bankdesk.bank.Schedule(de.bankdesk.bank.Schedule.Unit.MONTHLY, 1, 15);
        de.bankdesk.bank.StandingOrderData data = new de.bankdesk.bank.StandingOrderData(null, "Verein",
                "DE89370400440532013000", null, new java.math.BigDecimal("5.00"), "EUR", "Beitrag",
                TODAY.plusDays(20), schedule, null, null, true, true);
        de.bankdesk.bank.OrderResult created = connector.submitStandingOrder(login(), ENDPOINT,
                new de.bankdesk.bank.StandingOrderOrder(giro, "Erika Mustermann", data));
        assertThat(created.orderId()).isNotBlank();
        assertThat(interaction.tanRequests).hasSize(1);

        de.bankdesk.bank.StandingOrderData changed = new de.bankdesk.bank.StandingOrderData(created.orderId(),
                "Verein", "DE89370400440532013000", null, new java.math.BigDecimal("7.00"), "EUR", "Beitrag",
                TODAY.plusDays(20), schedule, null, null, true, true);
        connector.submitStandingOrder(login(), ENDPOINT, new de.bankdesk.bank.StandingOrderOrder(giro, "E", changed));
        assertThat(connector.fetchOrders(login(), ENDPOINT, giro).standingOrders())
                .filteredOn(o -> o.orderId().equals(created.orderId())).singleElement()
                .satisfies(o -> assertThat(o.amount()).isEqualByComparingTo("7.00"));

        connector.deleteStandingOrder(login(), ENDPOINT, new de.bankdesk.bank.StandingOrderOrder(giro, "E", changed));
        de.bankdesk.bank.ScheduledTransferData scheduled = start.scheduledTransfers().get(0);
        connector.deleteScheduledTransfer(login(), ENDPOINT, giro, "E", scheduled);

        de.bankdesk.bank.OrdersResult end = connector.fetchOrders(login(), ENDPOINT, giro);
        assertThat(end.standingOrders()).hasSize(2);
        assertThat(end.scheduledTransfers()).isEmpty();
        assertThat(interaction.tanRequests).hasSize(4);
    }

    @Test
    void dauerauftragAbbrechenBeiDerTan() {
        String giro = giroIban();
        interaction.tan = Optional.empty();
        de.bankdesk.bank.StandingOrderData data = new de.bankdesk.bank.StandingOrderData(null, "Verein",
                "DE89370400440532013000", null, new java.math.BigDecimal("5.00"), "EUR", "",
                TODAY.plusDays(20), new de.bankdesk.bank.Schedule(de.bankdesk.bank.Schedule.Unit.WEEKLY, 1, 1), null,
                null, true, true);

        assertThatThrownBy(() -> connector.submitStandingOrder(login(), ENDPOINT,
                new de.bankdesk.bank.StandingOrderOrder(giro, "E", data)))
                .isInstanceOf(de.bankdesk.bank.UserCancelledException.class);
        assertThat(connector.fetchOrders(login(), ENDPOINT, giro).standingOrders()).hasSize(2);
    }

    // ---- Kontoauszüge ----------------------------------------------------------------------

    private String savingsIban() {
        return connector.synchronize(login(), ENDPOINT, SyncRequest.accountsAndBalances()).accounts().stream()
                .filter(account -> account.allowedJobs().contains(de.bankdesk.bank.BankJobs.STATEMENT))
                .map(SyncResult.AccountData::iban).findFirst().orElseThrow();
    }

    @Test
    void girokontoLiefertKontoauszuegeEinmalAlsPdf() {
        String giro = giroIban();

        de.bankdesk.bank.StatementsResult first = connector.fetchStatements(login(), ENDPOINT, giro, List.of());
        de.bankdesk.bank.StatementsResult second = connector.fetchStatements(login(), ENDPOINT, giro, List.of());

        assertThat(first.statements()).hasSize(2).allSatisfy(statement -> {
            assertThat(new String(statement.pdf(), 0, 5, java.nio.charset.StandardCharsets.US_ASCII))
                    .isEqualTo("%PDF-");
            assertThat(statement.receipt()).isNull();
        });
        assertThat(first.statements()).extracting(de.bankdesk.bank.StatementData::number).containsExactly(9, 10);
        assertThat(second.statements()).isEmpty();
        assertThat(interaction.tanRequests).hasSize(2);
    }

    @Test
    void tagesgeldLiefertUnquittierteAuszuegeErneut() {
        String savings = savingsIban();

        var first = connector.fetchStatements(login(), ENDPOINT, savings, List.of());
        assertThat(first.statements()).hasSize(2).allSatisfy(s -> assertThat(s.receipt()).isNotNull());

        var again = connector.fetchStatements(login(), ENDPOINT, savings, List.of());
        assertThat(again.statements()).hasSize(2);

        List<byte[]> receipts = first.statements().stream().map(de.bankdesk.bank.StatementData::receipt).toList();
        var confirmed = connector.fetchStatements(login(), ENDPOINT, savings, receipts);
        assertThat(confirmed.confirmedReceipts()).hasSize(2);
        assertThat(confirmed.statements()).isEmpty();
    }

    @Test
    void kontoauszuegeNurFuerGiroUndTagesgeld() {
        assertThatThrownBy(() -> connector.fetchStatements(login(), ENDPOINT, "DE02120300000000202051", List.of()))
                .hasMessageContaining("keine elektronischen Kontoauszüge");
    }

    @Test
    void kontoauszuegeMehrererKontenMitEinerTan() {
        var accounts = connector.synchronize(login(), ENDPOINT, SyncRequest.accountsAndBalances()).accounts();
        String giro = accounts.get(0).iban();
        String savings = accounts.get(1).iban();
        interaction.tanRequests.clear();

        var results = connector.fetchStatements(login(), ENDPOINT, List.of(
                new de.bankdesk.bank.StatementRequest(giro, List.of()),
                new de.bankdesk.bank.StatementRequest("DE02120300000000202051", List.of()),
                new de.bankdesk.bank.StatementRequest(savings, List.of())));

        assertThat(interaction.tanRequests).hasSize(1);
        assertThat(results).extracting(de.bankdesk.bank.AccountStatements::iban)
                .containsExactly(giro, "DE02120300000000202051", savings);
        assertThat(results.get(0).result().statements()).hasSize(2);
        assertThat(results.get(1).error()).contains("keine elektronischen Kontoauszüge");
        assertThat(results.get(2).result().statements()).hasSize(2);
    }

    @Test
    void auftraegeMehrererKontenEinzelneFehlerBleibenBeimKonto() {
        String giro = giroIban();

        var results = connector.fetchOrders(login(), ENDPOINT, List.of(giro, "DE02120300000000202051"));

        assertThat(results.get(0).result().standingOrders()).isNotEmpty();
        assertThat(results.get(1).error()).contains("keine Daueraufträge");
        assertThatThrownBy(() -> connector.fetchOrders(login(), ENDPOINT, List.of("DE02120300000000202051")))
                .hasMessageContaining("keine Daueraufträge");
    }
}
