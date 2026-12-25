package de.bankdesk.bank.amazon;

import de.bankdesk.bank.SyncRequest;
import de.bankdesk.bank.SyncResult;
import de.bankdesk.bank.SyncResult.AccountData;
import de.bankdesk.bank.SyncResult.BookingData;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Abruf der Amazon-Bestellungen über einen {@link AmazonBrowser}, in dem sich der Benutzer selbst anmeldet.
 * <ol>
 *   <li>„Ihre Zahlungen › Transaktionen“: je Zahlung ein Umsatz (neueste zuerst), geblättert bis zum Startdatum des
 *       Kontos ({@link SyncRequest#sinceFor}), beim ersten Abruf bis zum Ende.</li>
 *   <li>„Meine Bestellungen“: beim ersten (vollständigen) Abruf alle Jahre der Zeitraum-Auswahl; Bestellungen vor der
 *       ältesten Zahlung werden selbst zu Umsätzen (die Zahlungsseite reicht nur einige Jahre zurück). Danach nur die
 *       Jahre der neuen Zahlungen, geblättert bis alle Bestellnummern gefunden sind oder es nicht weitergeht.</li>
 * </ol>
 * Zwischen zwei Seiten wartet der Abruf kurz, damit Amazon keine Captchas schickt; erscheint trotzdem eins, zeigt der
 * Browser das Fenster wie zur Anmeldung. Logs nennen nur Anzahlen und Zeiträume, nie Artikel, Beträge oder Nummern.
 */
@Slf4j
@Component
public class AmazonConnector {

    /** Kennung des Amazon-Kontos ({@code Account.accountNumber}), ein Konto je Zugang. */
    public static final String ACCOUNT_ID = "amazon.de";
    static final URI TRANSACTIONS = URI.create("https://www.amazon.de/cpe/yourpayments/transactions");
    /** Beschriftung des Blätterns auf der Zahlungsseite. UNGEPRÜFT: welche Amazon zeigt. */
    static final List<String> NEXT_TRANSACTIONS = List.of("Nächste Seite", "Weiter", "Weiter→", "Weitere anzeigen");
    /** „Weiter →“ unter „Meine Bestellungen“ (GEPRÜFT laut Benutzer, 25.12.2026; Schreibweise mit/ohne Leerzeichen). */
    static final List<String> NEXT_ORDERS = List.of("Weiter→", "Weiter →", "Weiter");
    static final int MAX_PAGES = 100;
    static final int ORDERS_PER_PAGE = 10;
    /** ID der Zeitraum-Auswahl unter „Meine Bestellungen“ (laut Benutzer, 25.12.2026), Werte {@code year-JJJJ}. */
    static final String TIME_FILTER = "time-filter";
    private static final Pattern YEAR_OPTION = Pattern.compile("year-(\\d{4})");
    /** Ohne Zeitraum-Auswahl: so weit zurück (amazon.de seit 1998). */
    static final int FIRST_YEAR = 1998;

    private final AmazonBrowser browser;
    private final AmazonProbe probe;
    private final Clock clock;
    private final Duration pause;

    @Autowired
    public AmazonConnector(AmazonBrowser browser, AmazonProbe probe, Clock clock,
                           @Value("${bankdesk.amazon.pause-ms:500}") long pauseMillis) {
        this(browser, probe, clock, Duration.ofMillis(pauseMillis));
    }

    AmazonConnector(AmazonBrowser browser, AmazonProbe probe, Clock clock, Duration pause) {
        this.browser = browser;
        this.probe = probe;
        this.clock = clock;
        this.pause = pause;
    }

    /**
     * Bestellungen eines Jahres in „Meine Bestellungen“, ab der {@code start}-ten.
     * UNGEPRÜFT: Blättern über {@code startIndex}.
     */
    static URI orders(int year, int start) {
        return URI.create("https://www.amazon.de/your-orders/orders?timeFilter=year-" + year
                + (start > 0 ? "&startIndex=" + start : ""));
    }

    /** Blockiert (Seiten laden, ggf. Anmeldung im Fenster); nicht im JavaFX-Thread aufrufen. */
    public AmazonResult synchronize(SyncRequest request) {
        try {
            return read(request);
        } finally {
            browser.finish();
        }
    }

    private AmazonResult read(SyncRequest request) {
        if (!request.bookings()) {
            // Amazon hat keinen Saldo; ohne Umsätze gibt es nichts abzurufen.
            return new AmazonResult(new SyncResult(List.of(account(null, null)), List.of(), null), List.of());
        }
        List<String> warnings = new ArrayList<>();
        LocalDate since = request.sinceFor(ACCOUNT_ID);
        log.info("Amazon: Zahlungen {}.", since == null ? "vollständig" : "ab " + since);
        List<AmazonTransaction> transactions = transactions(since, warnings);

        List<BookingData> booked = new ArrayList<>();
        List<BookingData> pending = new ArrayList<>();
        for (AmazonTransaction transaction : transactions) {
            (transaction.booked() ? booked : pending).add(booking(transaction));
        }
        boolean full = since == null;
        List<AmazonOrderData> orders = full ? allOrders(transactions, warnings) : orders(transactions, warnings);
        List<BookingData> unpaid = full ? unpaidBookings(transactions, orders) : List.of();
        booked.addAll(unpaid);
        log.info("Amazon: {} Zahlungen ({} offen), {} Bestellungen, davon {} vor der ersten Zahlung{}.",
                booked.size() - unpaid.size(), pending.size(), orders.size(), unpaid.size(),
                transactions.isEmpty() ? "" : ", Zahlungen vom " + transactions.getLast().date() + " bis "
                        + transactions.getFirst().date());
        if (probe.isEnabled()) {
            warnings.add("Strukturprobe geschrieben nach " + probe.dir() + ".");
        }
        return new AmazonResult(new SyncResult(List.of(account(booked, pending)), warnings, null), orders);
    }

    private static AccountData account(List<BookingData> booked, List<BookingData> pending) {
        return new AccountData(null, null, "Amazon-Bestellungen", "Amazon", "EUR", null, null, booked, pending,
                Set.of(), ACCOUNT_ID);
    }

    /** Zahlungen ab {@code since} (ganze Tage; {@code null} = alle), neueste zuerst. */
    private List<AmazonTransaction> transactions(LocalDate since, List<String> warnings) {
        List<AmazonTransaction> result = new ArrayList<>();
        Map<AmazonTransaction, Integer> counted = new HashMap<>();
        int unreadable = 0;
        AmazonPage page = signedIn(TRANSACTIONS);
        for (int number = 1; number <= MAX_PAGES; number++) {
            probe.write("transaktionen-" + number, page);
            AmazonTextParser.Transactions parsed = AmazonTextParser.transactions(page.text());
            List<AmazonTransaction> fresh = fresh(counted, parsed.transactions());
            unreadable = fresh.size() < parsed.transactions().size() ? Math.max(unreadable, parsed.unreadable())
                    : unreadable + parsed.unreadable();
            if (!parsed.transactions().isEmpty()) {
                log.info("Amazon: Zahlungsseite {}: {} erkannt ({} bis {}), {} neu, {} unlesbar.", number,
                        parsed.transactions().size(), parsed.transactions().getLast().date(),
                        parsed.transactions().getFirst().date(), fresh.size(), parsed.unreadable());
            }
            boolean reachedStart = false;
            for (AmazonTransaction transaction : fresh) {
                if (since != null && transaction.date().isBefore(since)) {
                    reachedStart = true;
                } else {
                    result.add(transaction);
                }
            }
            if (fresh.isEmpty()) {
                if (number == 1) {
                    log.info("Amazon: keine Zahlungen auf der Zahlungsseite erkannt ({} Zeilen Text).",
                            page.text().lines().count());
                    warnings.add("Auf der Amazon-Zahlungsseite wurden keine Zahlungen erkannt. Bitte mit "
                            + "bankdesk.amazon.probe=true erneut abrufen und die Probe ansehen.");
                }
                break;
            }
            if (reachedStart) {
                log.info("Amazon: Startdatum auf Seite {} erreicht.", number);
                break;
            }
            pause();
            // GEPRÜFT (amazon.de, 25.12.2026): keine Schaltfläche, die Liste lädt beim Scrollen je 20 Zahlungen nach.
            Optional<AmazonPage> next = browser.click(NEXT_TRANSACTIONS).or(browser::loadMore);
            if (next.isEmpty()) {
                log.info("Amazon: Ende der Zahlungen nach Seite {}.", number);
                break;
            }
            page = next.get();
        }
        if (unreadable > 0) {
            warnings.add(unreadable + " Amazon-Zahlungen waren unlesbar und wurden übersprungen.");
        }

        result.sort(Comparator.comparing(AmazonTransaction::date).reversed());
        return result;
    }

    /**
     * Neue Einträge einer Seite. GEPRÜFT (amazon.de, 25.12.2026, Strukturprobe): Die Zahlungsliste wächst bis etwa 100
     * Einträge; danach bleiben die neuesten oben stehen, die Mitte fällt weg und unten kommen je 20 dazu. Eine
     * Überschneidung „Ende der vorigen = Anfang der neuen Seite“ gibt es deshalb nicht. Unabhängig von Reihenfolge und Lage:
     * Eine Zahlung zählt so oft, wie sie auf einer einzelnen Seite höchstens vorkommt (gleiche Zahlungen am selben Tag
     * stehen nebeneinander, also auf derselben Seite). {@code counted} merkt sich das über alle Seiten.
     */
    static List<AmazonTransaction> fresh(Map<AmazonTransaction, Integer> counted, List<AmazonTransaction> current) {
        Map<AmazonTransaction, Integer> onPage = new HashMap<>();
        List<AmazonTransaction> result = new ArrayList<>();
        for (AmazonTransaction transaction : current) {
            int count = onPage.merge(transaction, 1, Integer::sum);
            if (count > counted.getOrDefault(transaction, 0)) {
                counted.put(transaction, count);
                result.add(transaction);
            }
        }
        return result;
    }

    /**
     * Bestellungen zu den Bestellnummern der Zahlungen aus „Meine Bestellungen“: je Jahr der Zahlungen (im Januar auch
     * das Vorjahr, Bestellung und Zahlung liegen oft Tage auseinander), neuestes zuerst.
     */
    private List<AmazonOrderData> orders(List<AmazonTransaction> transactions, List<String> warnings) {
        Set<String> wanted = new HashSet<>();
        Set<Integer> years = new TreeSet<>(Comparator.reverseOrder());
        for (AmazonTransaction transaction : transactions) {
            wanted.addAll(transaction.orderIds());
            years.add(transaction.date().getYear());
            if (transaction.date().getMonthValue() == 1) {
                years.add(transaction.date().getYear() - 1);
            }
        }
        Map<String, AmazonOrderData> found = new LinkedHashMap<>();
        for (int year : years) {
            AmazonPage page = signedIn(orders(year, 0));
            probe.write("bestellungen-" + year, page);
            readYear(year, page, found, wanted);
            if (found.keySet().containsAll(wanted)) {
                break;
            }
        }
        warnMissing(wanted, found, warnings);
        return found.values().stream().filter(order -> wanted.contains(order.orderId())).toList();
    }

    /**
     * Vollständiger Abruf: alle Bestellungen aller Jahre, die „Meine Bestellungen“ anbietet (Auswahl
     * {@code time-filter}), auch die vor der ältesten Zahlung (die Zahlungsseite reicht nicht so weit zurück).
     */
    private List<AmazonOrderData> allOrders(List<AmazonTransaction> transactions, List<String> warnings) {
        Set<String> wanted = new HashSet<>();
        transactions.forEach(transaction -> wanted.addAll(transaction.orderIds()));
        int thisYear = LocalDate.now(clock).getYear();
        AmazonPage first = signedIn(orders(thisYear, 0));
        List<Integer> years = orderYears(browser.selectOptions(TIME_FILTER), thisYear);
        log.info("Amazon: Bestellungen aus {} Jahren werden gelesen.", years.size());
        Map<String, AmazonOrderData> found = new LinkedHashMap<>();
        for (int year : years) {
            AmazonPage page = year == thisYear ? first : signedIn(orders(year, 0));
            probe.write("bestellungen-" + year, page);
            readYear(year, page, found, null);
        }
        warnMissing(wanted, found, warnings);
        return List.copyOf(found.values());
    }

    /** Jahre aus den Werten der Zeitraum-Auswahl ({@code year-2024}), neuestes zuerst; ohne Auswahl bis 1998. */
    static List<Integer> orderYears(List<String> options, int thisYear) {
        Set<Integer> years = new TreeSet<>(Comparator.reverseOrder());
        for (String option : options) {
            Matcher matcher = YEAR_OPTION.matcher(option);
            if (matcher.matches()) {
                years.add(Integer.parseInt(matcher.group(1)));
            }
        }
        if (years.isEmpty()) {
            for (int year = thisYear; year >= FIRST_YEAR; year--) {
                years.add(year);
            }
        }
        return List.copyOf(years);
    }

    /**
     * Liest die Seiten eines Jahres ab {@code page}; hört auf, wenn es nicht weitergeht, nichts Neues kommt oder (mit
     * {@code wanted}) alle gesuchten gefunden sind.
     */
    private void readYear(int year, AmazonPage page, Map<String, AmazonOrderData> found, Set<String> wanted) {
        for (int start = 0; start < MAX_PAGES * ORDERS_PER_PAGE; start += ORDERS_PER_PAGE) {
            if (start > 0) {
                // „Weiter →“ unten auf der Seite; sonst die Adresse mit startIndex (UNGEPRÜFT)
                pause();
                int index = start;
                page = browser.click(NEXT_ORDERS).orElseGet(() -> signedIn(orders(year, index)));
            }
            AmazonTextParser.Orders parsed = AmazonTextParser.orders(page.text());
            boolean anyNew = false;
            for (AmazonOrderData order : parsed.orders()) {
                anyNew |= found.putIfAbsent(order.orderId(), order) == null;
            }
            if ((wanted != null && found.keySet().containsAll(wanted)) || !anyNew || !parsed.hasNext()) {
                return;
            }
        }
    }

    private static void warnMissing(Set<String> wanted, Map<String, AmazonOrderData> found, List<String> warnings) {
        long missing = wanted.stream().filter(id -> !found.containsKey(id)).count();
        if (missing > 0) {
            warnings.add(missing + " Amazon-Bestellungen ohne Artikel (nicht in „Meine Bestellungen“ gefunden).");
        }
    }

    /**
     * Umsätze für Bestellungen vor der ältesten Zahlung, die keiner Zahlung zugeordnet sind: Betrag = Summe der
     * Bestellung am Bestelltag, Zweck nur die Bestellnummer (stabil für den Fingerprint). Ohne Zahlungen keine, sonst
     * kämen dieselben Bestellungen später noch einmal als Zahlung. Stornierte und Bestellungen ohne Summe fehlen.
     */
    static List<BookingData> unpaidBookings(List<AmazonTransaction> transactions, List<AmazonOrderData> orders) {
        if (transactions.isEmpty()) {
            return List.of();
        }
        LocalDate firstPayment = transactions.stream().map(AmazonTransaction::date).min(Comparator.naturalOrder())
                .orElseThrow();
        Set<String> paid = new HashSet<>();
        transactions.forEach(transaction -> paid.addAll(transaction.orderIds()));
        List<BookingData> result = new ArrayList<>();
        for (AmazonOrderData order : orders) {
            boolean cancelled = order.status() != null && order.status().toLowerCase(Locale.ROOT).contains("storniert");
            if (order.orderDate() == null || !order.orderDate().isBefore(firstPayment) || paid.contains(order.orderId())
                    || cancelled || order.total() == null || order.total().signum() == 0) {
                continue;
            }
            result.add(new BookingData(order.orderDate(), order.orderDate(), order.total().negate(),
                    order.currency(), "Amazon.de", null, "Bestellnr. " + order.orderId(), order.orderId(), null));
        }
        result.sort(Comparator.comparing(BookingData::bookingDate).reversed());
        return result;
    }

    /**
     * Umsatz einer Zahlung. Der Verwendungszweck enthält nur Stabiles (Bestellnummer, Zahlungsmittel), weil er in den
     * Fingerprint eingeht; die Artikel setzt der Import-Filter als aufbereiteten Zweck.
     */
    static BookingData booking(AmazonTransaction transaction) {
        String orders = String.join(", ", transaction.orderIds());
        StringBuilder purpose = new StringBuilder();
        if (!orders.isEmpty()) {
            purpose.append("Bestellnr. ").append(orders);
        }
        if (transaction.paymentMethod() != null) {
            purpose.append(purpose.isEmpty() ? "" : " · ").append(transaction.paymentMethod());
        }
        return new BookingData(transaction.date(), transaction.date(), transaction.amount(), transaction.currency(),
                transaction.merchant(), null, purpose.isEmpty() ? null : purpose.toString(),
                orders.isEmpty() ? null : orders, null);
    }

    /** Lädt die Seite; landet der Browser bei Anmeldung oder Captcha, meldet sich der Benutzer im Fenster an. */
    private AmazonPage signedIn(URI url) {
        pause();
        AmazonPage page = browser.open(url);
        if (needsLogin(page)) {
            log.info("Amazon: Anmeldung im Browserfenster nötig.");
            browser.requestLogin(url);
            // Nach der Anmeldung lädt Amazon die Liste der Seite erst nach; mit Sitzung frisch laden.
            pause();
            page = browser.open(url);
            if (needsLogin(page)) {
                throw new IllegalStateException("Die Anmeldung bei Amazon hat nicht geklappt.");
            }
        }
        return page;
    }

    /**
     * Anmeldung ({@code /ap/signin}, 2FA {@code /ap/mfa}, Prüfung {@code /ap/cvf}) oder Captcha
     * ({@code /errors/validateCaptcha})? UNGEPRÜFT: weitere Zwischenseiten.
     */
    static boolean needsLogin(AmazonPage page) {
        String path = page.url() == null || page.url().getPath() == null ? "" : page.url().getPath();
        return path.startsWith("/ap/") || path.contains("validateCaptcha");
    }

    private void pause() {
        if (pause.isZero()) {
            return;
        }
        try {
            Thread.sleep(pause);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw new IllegalStateException("Abruf wurde unterbrochen.", e);
        }
    }
}
