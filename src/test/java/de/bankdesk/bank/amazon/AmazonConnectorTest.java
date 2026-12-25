package de.bankdesk.bank.amazon;

import de.bankdesk.bank.SyncRequest;
import de.bankdesk.bank.SyncResult.AccountData;
import de.bankdesk.bank.SyncResult.BookingData;
import de.bankdesk.bank.UserCancelledException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;

import java.net.URI;
import java.nio.file.Files;
import java.nio.file.Path;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

/** Erfundene Seiten im Aufbau der Strukturprobe (amazon.de, 25.12.2026). */
class AmazonConnectorTest {

    private static final Clock CLOCK = Clock.fixed(Instant.parse("2026-12-24T10:00:00Z"), ZoneId.of("Europe/Berlin"));
    private static final URI SIGN_IN = URI.create("https://www.amazon.de/ap/signin?openid.return_to=x");

    private static final String PAGE_1 = """
            Hallo, Erika
            23. Dezember 2026·Amazon.de
            Bankkonto•••4711
            Bestellnummer 302-1111111-1111111
            -€23.45
            Berechnet
            22. Dezember 2026·Amazon.de
            Bankkonto•••4711
            Bestellnummer 302-2222222-2222222
            +€10.00
            Erstattet
            Nächste Seite
            """;
    private static final String PAGE_2 = """
            20. Dezember 2026·AMZN Mktp DE
            Girokonto•••0815
            Bestellnummer 302-3333333-3333333
            -€5.99
            Berechnet
            1. Dezember 2026·AMZN Mktp DE
            Girokonto•••0815
            Bestellnummer 302-4444444-4444444
            -€7.00
            Berechnet
            """;

    private static String order(String id, String day, String total, String article) {
        return "BESTELLUNG AUFGEGEBEN\n" + day + "\nSUMME\n" + total + "\nBESTELLNR. " + id
                + "\nBestelldetails anzeigen   Rechnung\nZugestellt: 24. Dezember\n \n" + article
                + "\nNochmals kaufen\n";
    }

    private static final String ORDERS_1 = "12 Bestellungen aufgegeben in\n2026\n" + order("302-1111111-1111111", "21. Dezember 2026", "23,45 €", "Teekanne")
            + order("302-2222222-2222222", "19. Dezember 2026", "10,00 €", "Tasse")
            + "←Zurück\n1\n2\nWeiter→\n";
    private static final String ORDERS_2 = order("302-3333333-3333333", "18. Dezember 2026", "5,99 €", "Löffel")
            + order("302-4444444-4444444", "30. November 2026", "7,00 €", "Untersetzer") + "←Zurück\n1\n2\n";

    /** Vor der ältesten Zahlung: eine Bestellung, eine stornierte. */
    private static final String ORDERS_2023 = order("302-5555555-5555555", "3. März 2023", "12,50 €", "Kerze")
            + "BESTELLUNG AUFGEGEBEN\n4. März 2023\nSUMME\n8,00 €\nBESTELLNR. 302-6666666-6666666"
            + "\nBestelldetails anzeigen   Rechnung\nStorniert\n \nVase\nNochmals kaufen\n←Zurück\n1\n";

    /** Liefert erfundene Seiten; ohne Anmeldung landet jede Seite bei der Anmeldung. */
    private static class FakeBrowser implements AmazonBrowser {
        boolean signedIn;
        boolean cancelLogin;
        /** Wie amazon.de: keine Schaltfläche, die Seite wächst beim Scrollen. */
        boolean scrolling;
        boolean finished;
        /** „Weiter →“ unter den Bestellungen anklickbar. */
        boolean ordersByClick;
        /** Amazon liefert über die Adresse einer Bestellseite immer die erste. */
        boolean directIgnored;
        /** Beim Scrollen fällt oben weg, was unten dazukommt (Ausschnitt). */
        boolean window;
        List<String> yearOptions = List.of("last30", "year-2026", "year-2023");
        int transactionPage;
        final List<URI> opened = new ArrayList<>();
        final List<URI> logins = new ArrayList<>();

        @Override
        public AmazonPage open(URI url) {
            opened.add(url);
            return signedIn ? page(url) : new AmazonPage(SIGN_IN, "Amazon Anmelden", "E-Mail-Adresse", "");
        }

        @Override
        public AmazonPage requestLogin(URI target) {
            logins.add(target);
            if (cancelLogin) {
                throw new UserCancelledException();
            }
            signedIn = true;
            return page(target);
        }

        @Override
        public Optional<AmazonPage> loadMore() {
            if (scrolling && transactionPage == 1) {
                transactionPage = 2;
                // im Ausschnitt ist die erste Zahlung angeschnitten, die zweite bleibt, neue kommen in anderer Lage
                String text = window ? "Bestellnummer 302-1111111-1111111\n-€23.45\nBerechnet\n"
                        + PAGE_2 + PAGE_1.substring(PAGE_1.indexOf("22. Dezember")) : PAGE_1 + PAGE_2;
                return Optional.of(new AmazonPage(AmazonConnector.TRANSACTIONS, "Ihre Zahlungen", text, "div.a-box"));
            }
            return Optional.empty();
        }

        @Override
        public void finish() {
            finished = true;
        }

        @Override
        public List<String> selectOptions(String id) {
            return id.equals(AmazonConnector.TIME_FILTER) ? yearOptions : List.of();
        }

        @Override
        public Optional<AmazonPage> click(List<String> labels) {
            if (ordersByClick && labels.contains("Weiter →")) {
                ordersByClick = false;
                return Optional.of(new AmazonPage(AmazonConnector.ordersPage(2026, 2), "Meine Bestellungen", ORDERS_2,
                        ""));
            }
            if (!scrolling && transactionPage == 1 && labels.contains("Nächste Seite")) {
                transactionPage = 2;
                return Optional.of(new AmazonPage(AmazonConnector.TRANSACTIONS, "Ihre Zahlungen", PAGE_2,
                        "div.a-box"));
            }
            return Optional.empty();
        }

        private AmazonPage page(URI url) {
            if (url.equals(AmazonConnector.TRANSACTIONS)) {
                transactionPage = 1;
                return new AmazonPage(url, "Ihre Zahlungen", PAGE_1 + "erika@example.org\n",
                        "div.a-box\n  span.a-size-base");
            }
            String text = url.getQuery().contains("startIndex=10") && !directIgnored ? ORDERS_2
                    : url.getQuery().contains("year-2026") ? ORDERS_1
                    : url.getQuery().contains("year-2023") ? ORDERS_2023 : "";
            return new AmazonPage(url, "Meine Bestellungen", text, "");
        }
    }

    private static AmazonConnector connector(FakeBrowser browser, AmazonProbe probe) {
        return new AmazonConnector(browser, probe, CLOCK, Duration.ZERO);
    }

    private static AmazonConnector connector(FakeBrowser browser) {
        return connector(browser, new AmazonProbe(false, "unbenutzt"));
    }

    @Test
    void ersterAbrufBlaettertBisZumEndeUndFindetAlleBestellungen() {
        FakeBrowser browser = new FakeBrowser();

        AmazonResult result = connector(browser).synchronize(SyncRequest.withBookings(Map.of()));

        assertThat(browser.logins).containsExactly(AmazonConnector.TRANSACTIONS);
        // nach der Anmeldung frisch geladen, weil Amazon die Liste erst nachlädt
        assertThat(browser.opened).startsWith(AmazonConnector.TRANSACTIONS, AmazonConnector.TRANSACTIONS);
        AccountData account = result.sync().accounts().getFirst();
        assertThat(account.iban()).isNull();
        assertThat(account.accountNumber()).isEqualTo(AmazonConnector.ACCOUNT_ID);
        assertThat(account.allowedJobs()).isEmpty();
        assertThat(account.balance()).isNull();
        assertThat(account.bookings()).extracting(BookingData::amount)
                .usingElementComparator(java.math.BigDecimal::compareTo)
                .containsExactly(new java.math.BigDecimal("-23.45"), new java.math.BigDecimal("10.00"),
                        new java.math.BigDecimal("-5.99"), new java.math.BigDecimal("-7.00"),
                        new java.math.BigDecimal("-12.50"));
        BookingData old = account.bookings().getLast();
        assertThat(old.bookingDate()).isEqualTo(LocalDate.of(2023, 3, 3));
        assertThat(old.purpose()).isEqualTo("Bestellnr. 302-5555555-5555555");
        assertThat(old.bankReference()).isEqualTo("302-5555555-5555555");
        BookingData first = account.bookings().getFirst();
        assertThat(first.bookingDate()).isEqualTo(LocalDate.of(2026, 12, 23));
        assertThat(first.counterpartyName()).isEqualTo("Amazon.de");
        assertThat(first.purpose()).isEqualTo("Bestellnr. 302-1111111-1111111 · Bankkonto •••4711");
        assertThat(first.bankReference()).isEqualTo("302-1111111-1111111");
        assertThat(result.orders()).extracting(AmazonOrderData::orderId).containsExactlyInAnyOrder(
                "302-1111111-1111111", "302-2222222-2222222", "302-3333333-3333333", "302-4444444-4444444",
                "302-5555555-5555555", "302-6666666-6666666");
        assertThat(browser.opened).contains(AmazonConnector.ordersPage(2026, 2), AmazonConnector.orders(2023))
                .doesNotContain(AmazonConnector.orders(2025));
        assertThat(result.sync().warnings()).isEmpty();

        connector(browser).synchronize(SyncRequest.withBookings(Map.of()));
        assertThat(browser.logins).hasSize(1);
    }

    @Test
    void nachgeladeneZahlungenZaehlenNurEinmal() {
        FakeBrowser browser = new FakeBrowser();
        browser.signedIn = true;
        browser.scrolling = true;

        AmazonResult result = connector(browser).synchronize(SyncRequest.withBookings(Map.of()));

        assertThat(result.sync().accounts().getFirst().bookings()).extracting(BookingData::bankReference)
                .containsExactly("302-1111111-1111111", "302-2222222-2222222", "302-3333333-3333333",
                        "302-4444444-4444444", "302-5555555-5555555");
        assertThat(result.sync().warnings()).isEmpty();
        assertThat(browser.finished).isTrue();
    }

    @Test
    void ausschnittBeimScrollenZaehltJedeZahlungEinmal() {
        FakeBrowser browser = new FakeBrowser();
        browser.signedIn = true;
        browser.scrolling = true;
        browser.window = true;

        AmazonResult result = connector(browser).synchronize(SyncRequest.withBookings(Map.of()));

        assertThat(result.sync().accounts().getFirst().bookings()).extracting(BookingData::bankReference)
                .startsWith("302-1111111-1111111", "302-2222222-2222222", "302-3333333-3333333",
                        "302-4444444-4444444")
                .doesNotHaveDuplicates();
    }

    @Test
    void jedeZahlungZaehltSoOftWieAufEinerSeiteHoechstens() {
        AmazonTransaction a = transaction(23);
        AmazonTransaction b = transaction(22);
        AmazonTransaction c = transaction(21);
        AmazonTransaction d = transaction(20);
        java.util.Map<AmazonTransaction, Integer> counted = new java.util.HashMap<>();

        assertThat(AmazonConnector.fresh(counted, List.of(a, b))).containsExactly(a, b);
        assertThat(AmazonConnector.fresh(counted, List.of(a, b, c))).containsExactly(c); // gewachsen
        assertThat(AmazonConnector.fresh(counted, List.of(b, c, d))).containsExactly(d); // Ausschnitt
        assertThat(AmazonConnector.fresh(counted, List.of(d, c, b))).isEmpty(); // andere Reihenfolge
        assertThat(AmazonConnector.fresh(counted, List.of(d, d))).containsExactly(d); // zwei gleiche am selben Tag
        assertThat(AmazonConnector.fresh(counted, List.of(c, d, d))).isEmpty();
    }

    private static AmazonTransaction transaction(int day) {
        return new AmazonTransaction(LocalDate.of(2026, 12, day), "Amazon.de", null, List.of(),
                new java.math.BigDecimal("-1.00"), "EUR", "Berechnet");
    }

    @Test
    void jahreAusDerZeitraumAuswahl() {
        assertThat(AmazonConnector.orderYears(List.of("last30", "months-3", "year-2024", "year-2002", "year-2026"),
                2026)).containsExactly(2026, 2024, 2002);
        assertThat(AmazonConnector.orderYears(List.of(), 2026)).hasSize(2026 - AmazonConnector.FIRST_YEAR + 1)
                .startsWith(2026).endsWith(AmazonConnector.FIRST_YEAR);
    }

    @Test
    void bestellseitenUeberIhreAdresse() {
        FakeBrowser browser = new FakeBrowser();
        browser.signedIn = true;
        browser.ordersByClick = true;

        AmazonResult result = connector(browser).synchronize(SyncRequest.withBookings(Map.of()));

        assertThat(result.orders()).hasSize(6);
        assertThat(browser.opened).contains(AmazonConnector.ordersPage(2026, 2));
        assertThat(browser.ordersByClick).isTrue(); // nicht geklickt
    }

    @Test
    void bestellungenPerWeiterWennDieAdresseNichtGeht() {
        FakeBrowser browser = new FakeBrowser();
        browser.signedIn = true;
        browser.ordersByClick = true;
        browser.directIgnored = true;

        AmazonResult result = connector(browser).synchronize(SyncRequest.withBookings(Map.of()));

        assertThat(result.orders()).hasSize(6);
        assertThat(browser.ordersByClick).isFalse(); // geklickt
    }

    @Test
    void nacheinanderPerWeiterOhneParallelesLaden() {
        FakeBrowser browser = new FakeBrowser();
        browser.signedIn = true;
        browser.ordersByClick = true;

        AmazonResult result = new AmazonConnector(browser, new AmazonProbe(false, "unbenutzt"), CLOCK, Duration.ZERO,
                1).synchronize(SyncRequest.withBookings(Map.of()));

        assertThat(result.orders()).hasSize(6);
        assertThat(browser.opened).doesNotContain(AmazonConnector.ordersPage(2026, 2));
    }

    @Test
    void adresseDerBestellseiteWieDieLinksDerSeite() {
        assertThat(AmazonConnector.ordersPage(2026, 1))
                .hasToString("https://www.amazon.de/your-orders/orders?timeFilter=year-2026");
        assertThat(AmazonConnector.ordersPage(2026, 3)).hasToString("https://www.amazon.de/your-orders/orders"
                + "?timeFilter=year-2026&page=2&startIndex=20&ref_=ppx_yo2ov_dt_b_pagination_2_3");
    }

    @Test
    void folgeabrufEndetAmStartdatum() {
        FakeBrowser browser = new FakeBrowser();
        browser.signedIn = true;

        AmazonResult result = connector(browser).synchronize(
                SyncRequest.withBookings(Map.of(AmazonConnector.ACCOUNT_ID, LocalDate.of(2026, 12, 22))));

        assertThat(result.sync().accounts().getFirst().bookings()).hasSize(2);
        assertThat(browser.transactionPage).isEqualTo(2); // Seite 1 reicht noch nicht vor das Startdatum
        assertThat(result.orders()).extracting(AmazonOrderData::orderId)
                .containsExactlyInAnyOrder("302-1111111-1111111", "302-2222222-2222222");
        assertThat(browser.opened).doesNotContain(AmazonConnector.ordersPage(2026, 2));
    }

    @Test
    void hinweisWennDieZahlungsseiteNichtsErkennenLaesst() {
        FakeBrowser browser = new FakeBrowser() {
            @Override
            public AmazonPage open(URI url) {
                return url.equals(AmazonConnector.TRANSACTIONS)
                        ? new AmazonPage(url, "Ihre Zahlungen", "Hallo, Erika\nWird geladen …", "") : super.open(url);
            }
        };
        browser.signedIn = true;

        AmazonResult result = connector(browser).synchronize(SyncRequest.withBookings(Map.of()));

        assertThat(result.sync().accounts().getFirst().bookings()).isEmpty();
        assertThat(result.sync().warnings()).anyMatch(w -> w.contains("keine Zahlungen erkannt"));
    }

    @Test
    void abbruchDerAnmeldung() {
        FakeBrowser browser = new FakeBrowser();
        browser.cancelLogin = true;

        assertThatThrownBy(() -> connector(browser).synchronize(SyncRequest.withBookings(Map.of())))
                .isInstanceOf(UserCancelledException.class);
        assertThat(browser.finished).isTrue();
    }

    @Test
    void erkenntAnmeldungUndCaptcha() {
        assertThat(AmazonConnector.needsLogin(new AmazonPage(SIGN_IN, null, null, null))).isTrue();
        assertThat(AmazonConnector.needsLogin(new AmazonPage(
                URI.create("https://www.amazon.de/errors/validateCaptcha"), null, null, null))).isTrue();
        assertThat(AmazonConnector.needsLogin(new AmazonPage(AmazonConnector.TRANSACTIONS, null, null, null)))
                .isFalse();
    }

    @Test
    void strukturprobeOhneZiffernUndEmail(@TempDir Path dir) throws Exception {
        FakeBrowser browser = new FakeBrowser();
        browser.signedIn = true;

        AmazonResult result = connector(browser, new AmazonProbe(true, dir.toString()))
                .synchronize(SyncRequest.withBookings(Map.of()));

        assertThat(result.sync().warnings()).anyMatch(w -> w.startsWith("Strukturprobe geschrieben"));
        String probe = Files.readString(dir.resolve("transaktionen-1.txt"));
        assertThat(probe).contains("99. Dezember 9999", "Bestellnummer 999-9999999-9999999", "-€99.99", "x@x",
                "span.a-size-base");
        assertThat(probe).doesNotContain("302-1111111", "erika@example.org", "23.45");
        assertThat(dir.resolve("transaktionen-2.txt")).exists();
        assertThat(dir.resolve("bestellungen-2026.txt")).exists();
    }
}
