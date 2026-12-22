package de.bankdesk.bank.mock;

import de.bankdesk.bank.BankConnector;
import de.bankdesk.bank.BankEndpoint;
import de.bankdesk.bank.BankInteraction;
import de.bankdesk.bank.BankJobs;
import de.bankdesk.bank.BankLogin;
import de.bankdesk.bank.OrderResult;
import de.bankdesk.bank.OrdersResult;
import de.bankdesk.bank.PayeeCheck;
import de.bankdesk.bank.Schedule;
import de.bankdesk.bank.ScheduledTransferData;
import de.bankdesk.bank.StandingOrderData;
import de.bankdesk.bank.StandingOrderOrder;
import de.bankdesk.bank.StatementData;
import de.bankdesk.bank.StatementsResult;
import de.bankdesk.bank.SyncRequest;
import de.bankdesk.bank.SyncResult;
import de.bankdesk.bank.SyncResult.AccountData;
import de.bankdesk.bank.SyncResult.BalanceData;
import de.bankdesk.bank.SyncResult.BookingData;
import de.bankdesk.bank.SyncResult.DepotData;
import de.bankdesk.bank.SyncResult.DepotTransactionData;
import de.bankdesk.bank.SyncResult.PositionData;
import de.bankdesk.bank.TransferOrder;
import de.bankdesk.bank.TransferResult;
import de.bankdesk.bank.TanContext;
import de.bankdesk.bank.AccountOrders;
import de.bankdesk.bank.AccountStatements;
import de.bankdesk.bank.StatementRequest;
import de.bankdesk.bank.UserCancelledException;
import de.bankdesk.bank.WrongPinException;
import de.bankdesk.domain.Amounts;
import de.bankdesk.domain.Ibans;
import de.speedbanking.iban.IbanBuilder;
import de.speedbanking.iban.IbanRegistry;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import java.math.BigDecimal;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Comparator;
import java.util.List;
import java.util.Set;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;

/**
 * Mock-Bank mit festen Testdaten. Standard während der Entwicklung und in allen Tests; die echte
 * Anbindung läuft nur mit dem Profil {@code fints}.
 *
 * <p>Verhalten:
 * <ul>
 *   <li>Je Zugang (BLZ + Benutzerkennung) immer dieselben zwei Konten: Girokonto und Tagesgeld.</li>
 *   <li>Umsätze sind deterministisch aus dem Datum erzeugt; ein erneuter Abruf liefert dieselben
 *       Daten (zum Testen der Duplikaterkennung), inklusive identischer Buchungen am selben Tag.</li>
 *   <li>Umsätze reichen 400 Tage zurück; ohne Startdatum kommen alle.</li>
 *   <li>Umsätze älter als 90 Tage verlangen eine TAN (wie bei PSD2).</li>
 *   <li>PIN "falsch" wird abgelehnt ({@link WrongPinException}).</li>
 *   <li>Überweisungen: Empfängerprüfung für {@link #KNOWN_PAYEE_IBAN}, danach immer eine TAN.</li>
 *   <li>Daueraufträge und Terminüberweisungen nur beim Girokonto: zu Beginn zwei Daueraufträge und eine
 *       Terminüberweisung, im Speicher geführt (nach einem Neustart wieder der Anfangsstand). Abruf ohne TAN,
 *       Anlegen, Ändern und Löschen mit TAN, Empfängerprüfung wie bei Überweisungen.</li>
 *   <li>Elektronische Kontoauszüge (PDF, je einer für die beiden Vormonate, Abruf mit TAN): Girokonto wie die DKB
 *       (HKEKP, einmal geliefert), Tagesgeld wie die Commerzbank (HKEKA mit Quittung HKQTG; ohne Quittung kommen
 *       die Auszüge beim nächsten Abruf erneut).</li>
 * </ul>
 */
@Service
@Profile("!fints")
public class MockBankConnector implements BankConnector {

    private static final String NO_STATEMENTS =
            "Mock-Bank: Für dieses Konto gibt es keine elektronischen Kontoauszüge.";

    /** Für diese IBAN kennt die Mock-Bank den Kontoinhaber und prüft den Namen. */
    public static final String KNOWN_PAYEE_IBAN = "DE14123456780000004711";
    public static final String KNOWN_PAYEE_NAME = "Max Mustermann";

    private static final int DAYS_WITHOUT_TAN = 90;
    private static final int HISTORY_DAYS = 400;
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MM/yyyy", Locale.GERMANY);

    private final BankInteraction interaction;
    private final Clock clock;
    private final long delayMs;
    /** Daueraufträge und Terminüberweisungen je IBAN (nur Girokonten). */
    private final Map<String, MockOrders> orders = new ConcurrentHashMap<>();
    private final AtomicInteger nextOrderId = new AtomicInteger(1000);
    /** Elektronische Kontoauszüge je IBAN (Girokonto wie DKB, Tagesgeld wie Commerzbank mit Quittung). */
    private final Map<String, MockStatements> statements = new ConcurrentHashMap<>();

    private static final class MockStatements {
        /** Noch nie geliefert. */
        final List<StatementData> fresh = new ArrayList<>();
        /** Geliefert, aber noch nicht quittiert; die Bank liefert sie erneut. */
        final List<StatementData> awaitingReceipt = new ArrayList<>();
    }

    private static final class MockOrders {
        final List<StandingOrderData> standing = new ArrayList<>();
        final List<ScheduledTransferData> scheduled = new ArrayList<>();
    }

    public MockBankConnector(BankInteraction interaction, Clock clock,
                             @Value("${bankdesk.mock.delay-ms:0}") long delayMs) {
        this.interaction = interaction;
        this.clock = clock;
        this.delayMs = delayMs;
    }

    @Override
    public SyncResult synchronize(BankLogin login, BankEndpoint endpoint, SyncRequest request) {
        checkPin(login);
        pause();
        LocalDate today = LocalDate.now(clock);

        String giro = germanIban(login.bankCode(), "00" + accountBase(login));
        String savings = germanIban(login.bankCode(), "09" + accountBase(login));
        // Kreditkarte ohne IBAN, erkannt über die Kartennummer (erfunden, keine gültige Kartennummer)
        String card = "5400" + accountBase(login) + "0042";
        // Depot ohne IBAN, erkannt über die Depotnummer; Abruf ohne TAN
        String depot = "77" + accountBase(login);

        if (request.bookings()) {
            LocalDate oldest = List.of(giro, savings, card).stream()
                    .map(iban -> sinceOrDefault(request, iban, today))
                    .min(Comparator.naturalOrder())
                    .orElseThrow();
            if (oldest.isBefore(today.minusDays(DAYS_WITHOUT_TAN))) {
                interaction.askTan(TanContext.of(login), "Mock-Bank: Für Umsätze älter als " + DAYS_WITHOUT_TAN
                                + " Tage ist eine TAN nötig. Beliebige TAN eingeben.")
                        .orElseThrow(UserCancelledException::new);
            }
        }

        LocalDateTime now = LocalDateTime.now(clock);
        List<AccountData> accounts = List.of(
                new AccountData(giro, "MOCKDEM1XXX", "Girokonto", "Girokonto", "EUR", "Erika Mustermann",
                        request.balances() ? new BalanceData(GIRO_BALANCE, "EUR", now) : null,
                        request.bookings() ? since(withBalances(giroBookings(today), GIRO_BALANCE, null),
                                sinceOrDefault(request, giro, today)) : null,
                        request.bookings() ? giroPending(today) : null,
                        Set.of(BankJobs.BALANCE, BankJobs.BOOKINGS, BankJobs.TRANSFER, BankJobs.INSTANT_TRANSFER,
                                BankJobs.SCHEDULED_TRANSFER, BankJobs.SCHEDULED_TRANSFERS,
                                BankJobs.SCHEDULED_TRANSFER_DELETE, BankJobs.STANDING_ORDERS,
                                BankJobs.STANDING_ORDER_NEW, BankJobs.STANDING_ORDER_EDIT,
                                BankJobs.STANDING_ORDER_DELETE, BankJobs.STATEMENT_PDF)),
                new AccountData(savings, "MOCKDEM1XXX", "Tagesgeld", "Tagesgeldkonto", "EUR",
                        "Erika Mustermann",
                        request.balances() ? new BalanceData(SAVINGS_BALANCE, "EUR", now) : null,
                        request.bookings() ? since(withBalances(savingsBookings(today), SAVINGS_BALANCE,
                                savingsGap(today)), sinceOrDefault(request, savings, today)) : null,
                        null, Set.of(BankJobs.BALANCE, BankJobs.BOOKINGS, BankJobs.STATEMENT, BankJobs.RECEIPT)),
                new AccountData(null, null, "Mock Business Card", "50", "EUR", "Erika Mustermann",
                        request.balances() ? new BalanceData(new BigDecimal("-456.78"), "EUR", now) : null,
                        request.bookings() ? cardBookings(today, sinceOrDefault(request, card, today)) : null,
                        request.bookings() ? List.of() : null,
                        Set.of(BankJobs.CARD_BALANCE, BankJobs.CARD_BOOKINGS), card),
                new AccountData(null, null, "Mock Depot", "30", "EUR", "Erika Mustermann",
                        request.balances() ? new BalanceData(DEPOT_VALUE, "EUR", now) : null, null, null,
                        Set.of(BankJobs.DEPOT_LIST, BankJobs.DEPOT_TRANSACTIONS), depot,
                        new DepotData(request.balances() ? today : null,
                                request.balances() ? depotPositions(now) : null,
                                request.bookings() ? depotTransactions(today, sinceOrDefault(request, depot, today))
                                        : null)));
        return new SyncResult(accounts, List.of(), "MOCK");
    }

    @Override
    public TransferResult transfer(BankLogin login, BankEndpoint endpoint, TransferOrder order) {
        checkPin(login);
        pause();

        if (KNOWN_PAYEE_IBAN.equals(order.recipientIban())
                && !KNOWN_PAYEE_NAME.equalsIgnoreCase(order.recipientName().trim())) {
            boolean similar = order.recipientName().toLowerCase(Locale.ROOT).contains("mustermann");
            PayeeCheck check = new PayeeCheck("Mock-Bank: Der Name passt nicht zum Empfängerkonto.", List.of(
                    new PayeeCheck.Item(similar ? PayeeCheck.Status.CLOSE_MATCH : PayeeCheck.Status.NO_MATCH,
                            order.recipientName(), similar ? KNOWN_PAYEE_NAME : null, order.recipientIban(), null)));
            if (!interaction.confirmPayee(check)) {
                throw new UserCancelledException();
            }
        }

        String what = (order.instant() ? "Echtzeitüberweisung"
                : order.executionDate() == null ? "Überweisung" : "Terminüberweisung zum "
                + order.executionDate().format(DateTimeFormatter.ofPattern("dd.MM.yyyy")))
                + " über " + Amounts.format(order.amount(), order.currency())
                + " an " + order.recipientName() + " (" + Ibans.format(order.recipientIban()) + ")";
        interaction.askTan(TanContext.of(login), "Mock-Bank: " + what + " freigeben. Beliebige TAN eingeben.")
                .orElseThrow(UserCancelledException::new);
        pause();
        return new TransferResult(order.instant() ? "Mock-Bank: Echtzeitüberweisung ausgeführt."
                : "Mock-Bank: Auftrag angenommen.", "MOCK");
    }

    @Override
    public List<AccountOrders> fetchOrders(BankLogin login, BankEndpoint endpoint, List<String> ibans) {
        checkPin(login);
        pause();
        List<AccountOrders> results = new ArrayList<>();
        for (String iban : ibans) {
            try {
                MockOrders state = ordersOf(login, iban);
                synchronized (state) {
                    results.add(AccountOrders.ok(iban, new OrdersResult(List.copyOf(state.standing),
                            List.copyOf(state.scheduled), List.of(), "MOCK")));
                }
            } catch (IllegalStateException e) {
                results.add(AccountOrders.failed(iban, e.getMessage()));
            }
        }
        if (results.stream().allMatch(r -> r.error() != null)) {
            throw new IllegalStateException(results.getFirst().error());
        }
        return results;
    }

    @Override
    public OrderResult submitStandingOrder(BankLogin login, BankEndpoint endpoint, StandingOrderOrder order) {
        checkPin(login);
        pause();
        MockOrders state = ordersOf(login, order.sourceIban());
        StandingOrderData data = order.data();
        boolean edit = data.orderId() != null;
        if (edit && find(state, data.orderId()) == null) {
            throw new IllegalStateException("Mock-Bank: Dauerauftrag " + data.orderId() + " nicht gefunden.");
        }
        checkPayee(data.recipientName(), data.recipientIban());
        confirmWithTan(login, (edit ? "Dauerauftrag ändern: " : "Dauerauftrag anlegen: ")
                + Amounts.format(data.amount(), data.currency()) + " " + data.schedule().describe()
                + " an " + data.recipientName() + " (" + Ibans.format(data.recipientIban()) + ")");
        String orderId = edit ? data.orderId() : "DA" + nextOrderId.getAndIncrement();
        StandingOrderData stored = new StandingOrderData(orderId, data.recipientName(), data.recipientIban(),
                data.recipientBic(), data.amount(), data.currency(), data.purpose(), data.firstDate(),
                data.schedule(), data.lastDate(), data.firstDate(), true, true);
        synchronized (state) {
            state.standing.removeIf(o -> o.orderId().equals(orderId));
            state.standing.add(stored);
        }
        return new OrderResult(edit ? "Mock-Bank: Dauerauftrag geändert." : "Mock-Bank: Dauerauftrag angelegt.",
                orderId, "MOCK");
    }

    @Override
    public OrderResult deleteStandingOrder(BankLogin login, BankEndpoint endpoint, StandingOrderOrder order) {
        checkPin(login);
        pause();
        MockOrders state = ordersOf(login, order.sourceIban());
        StandingOrderData existing = find(state, order.data().orderId());
        if (existing == null) {
            throw new IllegalStateException("Mock-Bank: Dauerauftrag " + order.data().orderId() + " nicht gefunden.");
        }
        confirmWithTan(login, "Dauerauftrag an " + existing.recipientName() + " löschen");
        synchronized (state) {
            state.standing.remove(existing);
        }
        return new OrderResult("Mock-Bank: Dauerauftrag gelöscht.", null, "MOCK");
    }

    @Override
    public OrderResult deleteScheduledTransfer(BankLogin login, BankEndpoint endpoint, String sourceIban,
                                               String sourceOwnerName, ScheduledTransferData transfer) {
        checkPin(login);
        pause();
        MockOrders state = ordersOf(login, sourceIban);
        boolean removed;
        confirmWithTan(login, "Terminüberweisung an " + transfer.recipientName() + " löschen");
        synchronized (state) {
            removed = state.scheduled.removeIf(t -> t.orderId().equals(transfer.orderId()));
        }
        if (!removed) {
            throw new IllegalStateException("Mock-Bank: Terminüberweisung " + transfer.orderId() + " nicht gefunden.");
        }
        return new OrderResult("Mock-Bank: Terminüberweisung gelöscht.", null, "MOCK");
    }

    @Override
    public List<AccountStatements> fetchStatements(BankLogin login, BankEndpoint endpoint,
                                                   List<StatementRequest> requests) {
        checkPin(login);
        pause();
        String giro = germanIban(login.bankCode(), "00" + accountBase(login));
        String savings = germanIban(login.bankCode(), "09" + accountBase(login));
        if (requests.stream().noneMatch(r -> giro.equals(r.iban()) || savings.equals(r.iban()))) {
            throw new IllegalStateException(NO_STATEMENTS);
        }
        // Eine TAN für alle Konten der Sitzung, wie beim Dialogaufbau der Commerzbank
        interaction.askTan(TanContext.of(login), "Mock-Bank: Kontoauszüge abrufen. Beliebige TAN eingeben.")
                .orElseThrow(UserCancelledException::new);
        List<AccountStatements> results = new ArrayList<>();
        for (StatementRequest request : requests) {
            String iban = request.iban();
            if (!giro.equals(iban) && !savings.equals(iban)) {
                results.add(AccountStatements.failed(iban, NO_STATEMENTS));
                continue;
            }
            results.add(AccountStatements.ok(iban, statementsOf(iban, savings.equals(iban),
                    request.pendingReceipts())));
        }
        return results;
    }

    private StatementsResult statementsOf(String iban, boolean needsReceipt, List<byte[]> pendingReceipts) {
        MockStatements state = statements.computeIfAbsent(iban, key -> initialStatements(key, needsReceipt));
        synchronized (state) {
            List<byte[]> confirmed = new ArrayList<>();
            for (byte[] receipt : pendingReceipts) {
                if (state.awaitingReceipt.removeIf(statement -> Arrays.equals(statement.receipt(), receipt))) {
                    confirmed.add(receipt);
                }
            }
            List<StatementData> delivered = new ArrayList<>(state.awaitingReceipt);
            delivered.addAll(state.fresh);
            if (needsReceipt) {
                state.awaitingReceipt.addAll(state.fresh);
            }
            state.fresh.clear();
            List<String> warnings = pendingReceipts.size() > confirmed.size()
                    ? List.of("Mock-Bank: " + (pendingReceipts.size() - confirmed.size())
                    + " Quittung(en) unbekannt.") : List.of();
            return new StatementsResult(delivered, confirmed, warnings, "MOCK");
        }
    }

    /** Je ein Auszug für die beiden Vormonate; das Tagesgeld verlangt eine Quittung. */
    private MockStatements initialStatements(String iban, boolean needsReceipt) {
        MockStatements state = new MockStatements();
        LocalDate thisMonth = LocalDate.now(clock).withDayOfMonth(1);
        for (int back = 2; back >= 1; back--) {
            LocalDate start = thisMonth.minusMonths(back);
            LocalDate end = start.withDayOfMonth(start.lengthOfMonth());
            int number = start.getMonthValue();
            byte[] pdf = MockPdf.page(List.of(
                    "Mock-Bank - Kontoauszug " + number + "/" + start.getYear(),
                    "",
                    "Konto: " + Ibans.format(iban),
                    "Zeitraum: " + start.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")) + " bis "
                            + end.format(DateTimeFormatter.ofPattern("dd.MM.yyyy")),
                    "",
                    "Testdaten, kein echter Kontoauszug."));
            byte[] receipt = needsReceipt
                    ? ("QUITTUNG-" + iban + "-" + start.getYear() + "-" + number).getBytes(StandardCharsets.ISO_8859_1)
                    : null;
            state.fresh.add(new StatementData(start.getYear(), number, start, end, end.plusDays(1),
                    "Kontoauszug_" + start.getYear() + "_" + number + ".pdf", pdf, receipt));
        }
        return state;
    }

    /** Anfangsstand beim ersten Zugriff; nur das Girokonto des Zugangs hat Aufträge. */
    private MockOrders ordersOf(BankLogin login, String iban) {
        String giro = germanIban(login.bankCode(), "00" + accountBase(login));
        if (!giro.equals(iban)) {
            throw new IllegalStateException("Mock-Bank: Für dieses Konto gibt es keine Daueraufträge.");
        }
        return orders.computeIfAbsent(iban, key -> {
            LocalDate today = LocalDate.now(clock);
            LocalDate nextFirst = today.withDayOfMonth(1).plusMonths(1);
            MockOrders state = new MockOrders();
            state.standing.add(new StandingOrderData("DA0001", "Hausverwaltung Beispiel GmbH",
                    "DE02120300000000202051", null, new BigDecimal("850.00"), "EUR", "Miete Wohnung 3 OG",
                    LocalDate.of(2024, 1, 1), new Schedule(Schedule.Unit.MONTHLY, 1, 1), null, nextFirst,
                    true, true));
            state.standing.add(new StandingOrderData("DA0002", "Erika Mustermann", "DE02500105170137075030",
                    null, new BigDecimal("100.00"), "EUR", "Sparplan", LocalDate.of(2025, 1, 31),
                    new Schedule(Schedule.Unit.MONTHLY, 1, Schedule.LAST_DAY_OF_MONTH), LocalDate.of(2027, 12, 31),
                    today.withDayOfMonth(today.lengthOfMonth()), true, true));
            state.scheduled.add(new ScheduledTransferData("TU0001", "Stadtwerke Beispiel", "DE89370400440532013000",
                    null, new BigDecimal("120.50"), "EUR", "Jahresabrechnung", today.plusDays(10), true));
            return state;
        });
    }

    private static StandingOrderData find(MockOrders state, String orderId) {
        synchronized (state) {
            return state.standing.stream().filter(o -> o.orderId().equals(orderId)).findFirst().orElse(null);
        }
    }

    /** Empfängerprüfung wie bei Überweisungen: nur {@link #KNOWN_PAYEE_IBAN} hat einen bekannten Inhaber. */
    private void checkPayee(String name, String iban) {
        if (KNOWN_PAYEE_IBAN.equals(iban) && !KNOWN_PAYEE_NAME.equalsIgnoreCase(name.trim())) {
            boolean similar = name.toLowerCase(Locale.ROOT).contains("mustermann");
            PayeeCheck check = new PayeeCheck("Mock-Bank: Der Name passt nicht zum Empfängerkonto.", List.of(
                    new PayeeCheck.Item(similar ? PayeeCheck.Status.CLOSE_MATCH : PayeeCheck.Status.NO_MATCH,
                            name, similar ? KNOWN_PAYEE_NAME : null, iban, null)));
            if (!interaction.confirmPayee(check)) {
                throw new UserCancelledException();
            }
        }
    }

    private void confirmWithTan(BankLogin login, String what) {
        interaction.askTan(TanContext.of(login), "Mock-Bank: " + what + " freigeben. Beliebige TAN eingeben.")
                .orElseThrow(UserCancelledException::new);
        pause();
    }

    @Override
    public void deleteLocalData(String bankCode, String userId) {
        // Die Mock-Bank speichert nichts lokal.
    }

    // ---- Testdaten ------------------------------------------------------------------------

    /** Deutsche IBAN aus BLZ und Kontonummer (die Library füllt die Kontonummer links mit Nullen auf). */
    private static String germanIban(String bankCode, String accountNumber) {
        IbanBuilder.StandardIbanBuilder builder = IbanRegistry.DE.builder();
        return builder.bankCode(bankCode).accountNumber(accountNumber).build().toString();
    }

    private static LocalDate sinceOrDefault(SyncRequest request, String iban, LocalDate today) {
        LocalDate since = request.sinceFor(iban);
        return since != null ? since : today.minusDays(HISTORY_DAYS);
    }

    private static final BigDecimal GIRO_BALANCE = new BigDecimal("2345.67");
    private static final BigDecimal SAVINGS_BALANCE = new BigDecimal("10000.00");

    /**
     * Saldo nach jeder Buchung wie bei MT940: rückwärts vom aktuellen Saldo gerechnet. {@code gap} ist eine Buchung,
     * die in den Salden steckt, aber nicht geliefert wird (Lücke, um die Lückenerkennung zu zeigen); {@code null} =
     * keine.
     */
    private static List<BookingData> withBalances(List<BookingData> bookings, BigDecimal balance, BookingData gap) {
        List<BookingData> all = new ArrayList<>(bookings);
        if (gap != null) {
            int at = 0;
            while (at < all.size() && !all.get(at).bookingDate().isAfter(gap.bookingDate())) {
                at++;
            }
            all.add(at, gap);
        }
        List<BookingData> result = new ArrayList<>();
        BigDecimal running = balance;
        for (int i = all.size() - 1; i >= 0; i--) {
            BookingData booking = all.get(i);
            if (booking != gap) {
                result.addFirst(booking.withBalanceAfter(running));
            }
            running = running.subtract(booking.amount());
        }
        return result;
    }

    /** Nur Buchungen ab {@code since} (ganze Tage). */
    private static List<BookingData> since(List<BookingData> bookings, LocalDate since) {
        return bookings.stream().filter(booking -> !booking.bookingDate().isBefore(since)).toList();
    }

    /** Tagesgeld: eine Umbuchung vor gut zwei Monaten fehlt in der Lieferung, die Salden enthalten sie. */
    private static BookingData savingsGap(LocalDate today) {
        LocalDate day = today.minusDays(65);
        return booking(day, day, "-500.00", "Erika Mustermann", null, "Umbuchung auf Girokonto");
    }

    private static List<BookingData> giroBookings(LocalDate today) {
        List<BookingData> result = new ArrayList<>();
        for (LocalDate day = today.minusDays(HISTORY_DAYS); !day.isAfter(today); day = day.plusDays(1)) {
            int dom = day.getDayOfMonth();
            if (dom == 1) {
                result.add(booking(day, day, "3200.00", "Arbeitgeber GmbH", "DE89370400440532013000",
                        "Gehalt " + day.minusMonths(1).format(MONTH)));
            }
            if (dom == 3) {
                result.add(booking(day, day, "-950.00", "Hausverwaltung Schmidt", "DE48123456780900123456",
                        "Miete " + day.format(MONTH)));
            }
            if (dom == 15) {
                result.add(booking(day, day, "-85.00", "Stadtwerke", null,
                        "Abschlag Strom/Gas " + day.format(MONTH)));
            }
            if (day.getDayOfWeek().getValue() == 6) { // Samstag: Einkauf
                String cents = String.format(Locale.ROOT, "%02d", (day.getDayOfYear() * 37) % 100);
                result.add(booking(day, day, "-" + (20 + day.getDayOfYear() % 60) + "." + cents,
                        "Supermarkt Frisch", null, "Kartenzahlung Supermarkt"));
            }
            if (day.getDayOfYear() % 14 == 0) { // zwei identische Buchungen am selben Tag
                result.add(booking(day, day, "-3.50", "Café Bohne", null, "Kartenzahlung"));
                result.add(booking(day, day, "-3.50", "Café Bohne", null, "Kartenzahlung"));
            }
            if (day.getDayOfYear() % 45 == 7) {
                result.add(booking(day, day.plusDays(1), "49.99", "Versandhaus Online", null,
                        "Gutschrift Retoure"));
            }
        }
        return result;
    }

    /** Vorgemerkte Umsätze des Tages (werden nicht gespeichert, nur angezeigt). */
    private static List<BookingData> giroPending(LocalDate today) {
        return List.of(
                booking(today, today, "-12.80", "Bäckerei Korn", null, "Kartenzahlung (vorgemerkt)"),
                booking(today, today.plusDays(1), "-39.99", "Mobilfunk AG", "DE02120300000000202051",
                        "Lastschrift Mobilfunk " + today.format(MONTH)));
    }

    private static List<BookingData> savingsBookings(LocalDate today) {
        List<BookingData> result = new ArrayList<>();
        for (LocalDate day = today.minusDays(HISTORY_DAYS); !day.isAfter(today); day = day.plusDays(1)) {
            if (day.getDayOfMonth() == 1) {
                result.add(booking(day, day, "12.34", "Mock-Bank", null, "Zinsen " + day.minusMonths(1).format(MONTH)));
            }
        }
        return result;
    }

    /** Depotwert: Summe der Kurswerte aus {@link #depotPositions}. */
    private static final BigDecimal DEPOT_VALUE = new BigDecimal("15950.00");

    /** Drei erfundene Positionen: Fonds (Stück), Aktie (Stück), Anleihe (Nominal, Kurs in Prozent). */
    private static List<PositionData> depotPositions(LocalDateTime now) {
        LocalDateTime price = now.toLocalDate().atTime(17, 30);
        return List.of(
                new PositionData("DE000MOCK001", "MOCK01", "Mock Welt-ETF", new BigDecimal("80"), false,
                        new BigDecimal("100.00"), false, "EUR", price, new BigDecimal("8000.00"), "EUR",
                        new BigDecimal("85.00")),
                new PositionData("DE000MOCK002", "MOCK02", "Mock Industrie AG", new BigDecimal("25"), false,
                        new BigDecimal("118.00"), false, "EUR", price, new BigDecimal("2950.00"), "EUR",
                        new BigDecimal("120.00")),
                new PositionData("DE000MOCK003", "MOCK03", "Mock Bund 2030", new BigDecimal("5000"), true,
                        new BigDecimal("100.00"), true, "EUR", price, new BigDecimal("5000.00"), "EUR", null));
    }

    /** Sparplan: am 15. jedes Monats ein Kauf des ETF. */
    private static List<DepotTransactionData> depotTransactions(LocalDate today, LocalDate since) {
        List<DepotTransactionData> result = new ArrayList<>();
        for (LocalDate day = today.minusDays(HISTORY_DAYS); !day.isAfter(today); day = day.plusDays(1)) {
            if (!day.isBefore(since) && day.getDayOfMonth() == 15) {
                result.add(new DepotTransactionData(day, day.plusDays(2), "DE000MOCK001", "MOCK01", "Mock Welt-ETF",
                        new BigDecimal("2"), new BigDecimal("-200.00"), "EUR", null, "Sparplan",
                        "SP" + day.format(java.time.format.DateTimeFormatter.BASIC_ISO_DATE), false));
            }
        }
        return result;
    }

    /** Kartenzahlungen jeden Montag und Donnerstag, am Monatsersten der Ausgleich vom Girokonto. */
    private static List<BookingData> cardBookings(LocalDate today, LocalDate since) {
        List<BookingData> result = new ArrayList<>();
        for (LocalDate day = today.minusDays(HISTORY_DAYS); !day.isAfter(today); day = day.plusDays(1)) {
            if (day.isBefore(since)) {
                continue;
            }
            switch (day.getDayOfWeek()) {
                case MONDAY -> result.add(booking(day, day.minusDays(2), "-23.90", "Tankstelle Nord", null,
                        "Kartenzahlung Tankstelle Nord"));
                case THURSDAY -> result.add(booking(day, day.minusDays(1), "-64.50", "Hotel am Markt", null,
                        "Kartenzahlung Hotel am Markt"));
                default -> {
                }
            }
            if (day.getDayOfMonth() == 1) {
                result.add(booking(day, day, "350.00", "Erika Mustermann", null,
                        "Ausgleich Kreditkarte " + day.minusMonths(1).format(MONTH)));
            }
        }
        return result;
    }

    private static BookingData booking(LocalDate date, LocalDate valueDate, String amount, String counterparty,
                                       String counterpartyIban, String purpose) {
        return new BookingData(date, valueDate, new BigDecimal(amount), "EUR", counterparty, counterpartyIban,
                purpose, null);
    }

    // ---- Hilfsmethoden --------------------------------------------------------------------

    /** Acht stabile Ziffern je Benutzerkennung, damit jeder Zugang eigene Konten hat. */
    private static String accountBase(BankLogin login) {
        return String.format(Locale.ROOT, "%08d", Math.floorMod(login.userId().hashCode(), 100_000_000));
    }

    private static void checkPin(BankLogin login) {
        if (login.pin() == null || login.pin().length == 0 || Arrays.equals(login.pin(), "falsch".toCharArray())) {
            throw new WrongPinException("Mock-Bank: Die PIN wurde abgelehnt.");
        }
    }

    private void pause() {
        if (delayMs <= 0) {
            return;
        }
        try {
            Thread.sleep(delayMs);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Abruf wurde unterbrochen.", e);
        }
    }
}
