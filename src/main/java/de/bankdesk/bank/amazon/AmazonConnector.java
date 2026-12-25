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
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.TreeSet;

/**
 * Abruf der Amazon-Bestellungen über einen {@link AmazonBrowser}, in dem sich der Benutzer selbst anmeldet.
 * <ol>
 *   <li>„Ihre Zahlungen › Transaktionen“: je Zahlung ein Umsatz (neueste zuerst), geblättert bis zum Startdatum des
 *       Kontos ({@link SyncRequest#sinceFor}), beim ersten Abruf bis zum Ende.</li>
 *   <li>„Meine Bestellungen“ je Jahr der neuen Zahlungen: Artikel zu den Bestellnummern, geblättert bis alle gefunden
 *       sind oder es nicht weitergeht.</li>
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

    private final AmazonBrowser browser;
    private final AmazonProbe probe;
    private final Clock clock;
    private final Duration pause;

    @Autowired
    public AmazonConnector(AmazonBrowser browser, AmazonProbe probe, Clock clock,
                           @Value("${bankdesk.amazon.pause-ms:1000}") long pauseMillis) {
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
        List<AmazonOrderData> orders = orders(transactions, warnings);
        log.info("Amazon: {} Zahlungen ({} offen), {} Bestellungen{}.", booked.size(), pending.size(), orders.size(),
                transactions.isEmpty() ? "" : " vom " + transactions.getLast().date() + " bis "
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
        List<AmazonTransaction> previous = List.of();
        int unreadable = 0;
        AmazonPage page = signedIn(TRANSACTIONS);
        for (int number = 1; number <= MAX_PAGES; number++) {
            probe.write("transaktionen-" + number, page);
            AmazonTextParser.Transactions parsed = AmazonTextParser.transactions(page.text());
            List<AmazonTransaction> fresh = fresh(previous, parsed.transactions());
            unreadable = fresh.size() < parsed.transactions().size() ? Math.max(unreadable, parsed.unreadable())
                    : unreadable + parsed.unreadable();
            previous = parsed.transactions();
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
     * Neue Einträge einer Seite: Wuchs die Seite (nachgeladen beim Scrollen), nur die angehängten, sonst alle
     * (umgeblättert).
     */
    static List<AmazonTransaction> fresh(List<AmazonTransaction> previous, List<AmazonTransaction> current) {
        if (!previous.isEmpty() && current.size() >= previous.size()
                && current.subList(0, previous.size()).equals(previous)) {
            return current.subList(previous.size(), current.size());
        }
        return current;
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
                if (found.keySet().containsAll(wanted) || !anyNew || !parsed.hasNext()) {
                    break;
                }
            }
            if (found.keySet().containsAll(wanted)) {
                break;
            }
        }
        long missing = wanted.stream().filter(id -> !found.containsKey(id)).count();
        if (missing > 0) {
            warnings.add(missing + " Amazon-Bestellungen ohne Artikel (nicht in „Meine Bestellungen“ gefunden).");
        }
        return found.values().stream().filter(order -> wanted.contains(order.orderId())).toList();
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
