package de.bankdesk.bank.mock;

import de.bankdesk.bank.BankConnector;
import de.bankdesk.bank.BankEndpoint;
import de.bankdesk.bank.BankInteraction;
import de.bankdesk.bank.BankJobs;
import de.bankdesk.bank.BankLogin;
import de.bankdesk.bank.PayeeCheck;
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
 * </ul>
 */
@Service
@Profile("!fints")
public class MockBankConnector implements BankConnector {

    /** Für diese IBAN kennt die Mock-Bank den Kontoinhaber und prüft den Namen. */
    public static final String KNOWN_PAYEE_IBAN = "DE14123456780000004711";
    public static final String KNOWN_PAYEE_NAME = "Max Mustermann";

    private static final int DAYS_WITHOUT_TAN = 90;
    private static final int HISTORY_DAYS = 400;
    private static final DateTimeFormatter MONTH = DateTimeFormatter.ofPattern("MM/yyyy", Locale.GERMANY);

    private final BankInteraction interaction;
    private final Clock clock;
    private final long delayMs;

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
                interaction.askTan("Mock-Bank: Für Umsätze älter als " + DAYS_WITHOUT_TAN
                                + " Tage ist eine TAN nötig. Beliebige TAN eingeben.")
                        .orElseThrow(UserCancelledException::new);
            }
        }

        LocalDateTime now = LocalDateTime.now(clock);
        List<AccountData> accounts = List.of(
                new AccountData(giro, "MOCKDEM1XXX", "Girokonto", "Girokonto", "EUR", "Erika Mustermann",
                        request.balances() ? new BalanceData(new BigDecimal("2345.67"), "EUR", now) : null,
                        request.bookings() ? giroBookings(today, sinceOrDefault(request, giro, today)) : null,
                        request.bookings() ? giroPending(today) : null,
                        Set.of(BankJobs.BALANCE, BankJobs.BOOKINGS, BankJobs.TRANSFER, BankJobs.INSTANT_TRANSFER)),
                new AccountData(savings, "MOCKDEM1XXX", "Tagesgeld", "Tagesgeldkonto", "EUR",
                        "Erika Mustermann",
                        request.balances() ? new BalanceData(new BigDecimal("10000.00"), "EUR", now) : null,
                        request.bookings() ? savingsBookings(today, sinceOrDefault(request, savings, today)) : null,
                        null, Set.of(BankJobs.BALANCE, BankJobs.BOOKINGS)),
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
        interaction.askTan("Mock-Bank: " + what + " freigeben. Beliebige TAN eingeben.")
                .orElseThrow(UserCancelledException::new);
        pause();
        return new TransferResult(order.instant() ? "Mock-Bank: Echtzeitüberweisung ausgeführt."
                : "Mock-Bank: Auftrag angenommen.", "MOCK");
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

    private static List<BookingData> giroBookings(LocalDate today, LocalDate since) {
        List<BookingData> result = new ArrayList<>();
        for (LocalDate day = today.minusDays(HISTORY_DAYS); !day.isAfter(today); day = day.plusDays(1)) {
            if (day.isBefore(since)) {
                continue;
            }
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

    private static List<BookingData> savingsBookings(LocalDate today, LocalDate since) {
        List<BookingData> result = new ArrayList<>();
        for (LocalDate day = today.minusDays(HISTORY_DAYS); !day.isAfter(today); day = day.plusDays(1)) {
            if (!day.isBefore(since) && day.getDayOfMonth() == 1) {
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
