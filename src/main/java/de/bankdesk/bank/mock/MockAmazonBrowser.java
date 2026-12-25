package de.bankdesk.bank.mock;

import de.bankdesk.bank.amazon.AmazonBrowser;
import de.bankdesk.bank.amazon.AmazonPage;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

import java.math.BigDecimal;
import java.net.URI;
import java.time.Clock;
import java.time.LocalDate;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Optional;

/**
 * Amazon ohne Netz für Entwicklung, Tests und Demo: erfundene Seiten im Aufbau der echten (Strukturprobe vom
 * 25.12.2026), immer „angemeldet“. Zehn Bestellungen der letzten Wochen, eine davon erstattet, dazu eine vor drei
 * Jahren, die wie bei Amazon nicht mehr auf der Zahlungsseite steht; die Zahlungsseite lädt wie bei Amazon beim
 * Scrollen nach (je fünf).
 */
@Component
@Profile("!fints")
public class MockAmazonBrowser implements AmazonBrowser {

    private static final DateTimeFormatter DAY = DateTimeFormatter.ofPattern("d. MMMM yyyy", Locale.GERMAN);
    private static final int PER_PAGE = 5;

    private static final String[][] ARTICLES = {
            {"Druckerpatronen Multipack, schwarz und farbig", "1"},
            {"USB-C-Ladekabel, 2 m", "2"},
            {"Notizbuch A5, kariert", "3"},
            {"Pfeffermühle aus Holz", "1"},
            {"Kopierpapier A4, 500 Blatt", "2"},
            {"Bürolampe LED, dimmbar", "1"},
            {"Kugelschreiber, 10 Stück", "1"},
            {"Ordner breit, 5er-Pack", "1"},
            {"Tischkalender 2027", "1"},
            {"Schreibtischunterlage", "1"},
    };

    private final Clock clock;
    private int transactionPage = 1;

    public MockAmazonBrowser(Clock clock) {
        this.clock = clock;
    }

    private record Order(String id, LocalDate date, BigDecimal amount, String article, int quantity,
                         boolean refunded, boolean paid) {
    }

    private List<Order> orders() {
        LocalDate today = LocalDate.now(clock);
        List<Order> result = new ArrayList<>();
        for (int i = 0; i < ARTICLES.length; i++) {
            LocalDate day = today.minusDays(1 + 4L * i);
            BigDecimal amount = new BigDecimal(9 + 7 * i + ".99");
            result.add(new Order(String.format("302-%07d-%07d", 1000 + i, 5000 + i), day, amount, ARTICLES[i][0],
                    Integer.parseInt(ARTICLES[i][1]), i == 3, true));
        }
        result.add(new Order("302-0000999-0000999", today.minusYears(3), new BigDecimal("24.90"),
                "Wörterbuch Englisch–Deutsch", 1, false, false));
        return result;
    }

    @Override
    public AmazonPage open(URI url) {
        if (url.getPath().startsWith("/cpe/yourpayments")) {
            transactionPage = 1;
            return transactions();
        }
        String query = url.getQuery() == null ? "" : url.getQuery();
        int year = query.contains("year-") ? Integer.parseInt(query.replaceAll(".*year-(\\d{4}).*", "$1")) : 0;
        int start = query.contains("startIndex=") ? Integer.parseInt(query.replaceAll(".*startIndex=(\\d+).*", "$1"))
                : 0;
        return ordersPage(url, year, start);
    }

    @Override
    public AmazonPage requestLogin(URI target) {
        return open(target);
    }

    @Override
    public Optional<AmazonPage> click(List<String> labels) {
        return Optional.empty(); // die Zahlungsseite hat keine Schaltfläche zum Blättern
    }

    @Override
    public Optional<AmazonPage> loadMore() {
        if (transactionPage * PER_PAGE < entries().size()) {
            transactionPage++;
            return Optional.of(transactions());
        }
        return Optional.empty();
    }

    @Override
    public List<String> selectOptions(String id) {
        List<String> values = new ArrayList<>(List.of("last30", "months-3"));
        orders().stream().map(order -> "year-" + order.date().getYear()).distinct().sorted(Comparator.reverseOrder())
                .forEach(values::add);
        return values;
    }

    private AmazonPage transactions() {
        List<String> entries = entries();
        List<String> loaded = entries.subList(0, Math.min(transactionPage * PER_PAGE, entries.size()));
        String text = "Hallo, Erika\nKonto und Listen\n\nAnsicht Geschenkgutschein-Aktivität\n"
                + String.join("", loaded) + "Zurück zum Seitenanfang\n";
        return new AmazonPage(URI.create("https://www.amazon.de/cpe/yourpayments/transactions"), "Ihre Zahlungen",
                text, "");
    }

    /** Je bezahlter Bestellung eine Zahlung, die erstattete zusätzlich mit Erstattung zwei Tage später. */
    private List<String> entries() {
        List<String> entries = new ArrayList<>();
        for (Order order : orders()) {
            if (!order.paid()) {
                continue;
            }
            if (order.refunded()) {
                entries.add(entry(order.date().plusDays(2), "Amazon.de", order.id(), "+€" + order.amount(),
                        "Erstattet"));
            }
            entries.add(entry(order.date(), "AMZN Mktp DE", order.id(), "-€" + order.amount(), "Berechnet"));
        }
        return entries;
    }

    private static String entry(LocalDate day, String merchant, String orderId, String amount, String status) {
        return DAY.format(day) + "·" + merchant + "\nBankkonto•••4711\nBestellnummer " + orderId + "\n" + amount
                + "\n" + status + "\n";
    }

    private AmazonPage ordersPage(URI url, int year, int start) {
        List<Order> ofYear = orders().stream().filter(o -> o.date().getYear() == year).toList();
        StringBuilder text = new StringBuilder("Meine Bestellungen\n" + ofYear.size()
                + " Bestellungen aufgegeben in\n" + year + "\n");
        List<Order> page = ofYear.subList(Math.min(start, ofYear.size()), Math.min(start + 10, ofYear.size()));
        for (Order order : page) {
            text.append("BESTELLUNG AUFGEGEBEN\n").append(DAY.format(order.date())).append("\nSUMME\n")
                    .append(order.amount().toPlainString().replace('.', ',')).append(" €\nVERSANDADRESSE\n")
                    .append("Erika Mustermann\nBESTELLNR. ").append(order.id())
                    .append("\nBestelldetails anzeigen   Rechnung\n")
                    .append(order.refunded() ? "Erstattet\n" : "Zugestellt: " + order.date().plusDays(2).getDayOfMonth()
                            + ". " + order.date().plusDays(2).format(DateTimeFormatter.ofPattern("MMMM", Locale.GERMAN))
                            + "\n")
                    .append(order.quantity() > 1 ? " " + order.quantity() : " ").append('\n')
                    .append(order.article()).append("\nNochmals kaufen\n");
        }
        text.append("←Zurück\n1\n").append(start + 10 < ofYear.size() ? "Weiter→\n" : "");
        return new AmazonPage(url, "Meine Bestellungen", text.toString(), "");
    }
}
