package de.bankdesk.bank.amazon;

import de.bankdesk.bank.SyncRequest;
import de.bankdesk.bank.SyncResult;
import de.bankdesk.bank.SyncResult.AccountData;
import lombok.extern.slf4j.Slf4j;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Component;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/**
 * Abruf der Amazon-Bestellungen über einen {@link AmazonBrowser}, in dem sich der Benutzer selbst anmeldet. Liest
 * „Ihre Zahlungen › Transaktionen“ (je Zahlung ein Umsatz) und „Meine Bestellungen“ (Artikel je Bestellung).
 *
 * <p>UNGEPRÜFT: Aufbau der Seiten. Bis zur Strukturprobe ({@link AmazonProbe}) navigiert der Abruf nur und liefert das
 * Konto ohne Umsätze.
 */
@Slf4j
@Component
public class AmazonConnector {

    /** Kennung des Amazon-Kontos ({@code Account.accountNumber}), ein Konto je Zugang. */
    public static final String ACCOUNT_ID = "amazon.de";
    static final URI TRANSACTIONS = URI.create("https://www.amazon.de/cpe/yourpayments/transactions");

    private final AmazonBrowser browser;
    private final AmazonProbe probe;
    private final Clock clock;
    private final Duration pause;

    @Autowired
    public AmazonConnector(AmazonBrowser browser, AmazonProbe probe, Clock clock) {
        this(browser, probe, clock, Duration.ofSeconds(1));
    }

    AmazonConnector(AmazonBrowser browser, AmazonProbe probe, Clock clock, Duration pause) {
        this.browser = browser;
        this.probe = probe;
        this.clock = clock;
        this.pause = pause;
    }

    /** Bestellungen eines Jahres in „Meine Bestellungen“. */
    static URI orders(int year) {
        return URI.create("https://www.amazon.de/your-orders/orders?timeFilter=year-" + year);
    }

    /** Blockiert (Seiten laden, ggf. Anmeldung im Fenster); nicht im JavaFX-Thread aufrufen. */
    public SyncResult synchronize(SyncRequest request) {
        List<String> warnings = new ArrayList<>();
        AmazonPage transactions = signedIn(TRANSACTIONS);
        probe.write("transaktionen-1", transactions);
        int year = LocalDate.now(clock).getYear();
        AmazonPage orders = signedIn(orders(year));
        probe.write("bestellungen-" + year, orders);
        log.info("Amazon: Zahlungen und Bestellungen {} gelesen.", year);

        if (probe.isEnabled()) {
            warnings.add("Strukturprobe geschrieben nach " + probe.dir() + ".");
        } else {
            warnings.add("Amazon: Umsätze und Artikel werden noch nicht gelesen (in Arbeit).");
        }
        AccountData account = new AccountData(null, null, "Amazon-Bestellungen", "Amazon", "EUR", null, null,
                request.bookings() ? List.of() : null, request.bookings() ? List.of() : null, Set.of(), ACCOUNT_ID);
        return new SyncResult(List.of(account), warnings, null);
    }

    /** Lädt die Seite; landet der Browser bei Anmeldung oder Captcha, meldet sich der Benutzer im Fenster an. */
    private AmazonPage signedIn(URI url) {
        pause();
        AmazonPage page = browser.open(url);
        if (needsLogin(page)) {
            log.info("Amazon: Anmeldung im Browserfenster nötig.");
            page = browser.requestLogin(url);
        }
        return page;
    }

    /**
     * Anmeldung (`/ap/signin`, 2FA `/ap/mfa`, Prüfung `/ap/cvf`) oder Captcha (`/errors/validateCaptcha`)?
     * UNGEPRÜFT: weitere Zwischenseiten.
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
