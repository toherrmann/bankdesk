package de.bankdesk.service.filter;

import de.bankdesk.domain.Account;
import de.bankdesk.domain.AmazonOrder;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.AmazonOrderRepository;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Import-Filter „Amazon-Artikel bei Zahlungen“ (Feature 29b/30): Steht im Verwendungszweck eines Umsatzes auf
 * Bankkonto, Kreditkarte oder PayPal eine Amazon-Bestellnummer, die ein Amazon-Zugang kennt, kommen die Artikel vor den
 * aufbereiteten Zweck („2× Kabel; Lampe · 302-… AMZN Mktp DE“). Zugeordnet wird nur über die Bestellnummer
 * (Entscheidung des Benutzers), nicht über Betrag und Datum.
 *
 * <p>Läuft nach „Verwendungszweck aufbereiten“, der den Zweck im selben Lauf frisch setzt, und vor den Regeln, die so
 * auf Artikel reagieren können. Von Hand bearbeitete Zwecke bleiben. Kommen die Bestellungen erst später, ordnet
 * {@code AmazonPaymentMatcher} nach dem Amazon-Abruf nach.
 */
@Component
@Order(30)
public class AmazonPaymentFilter implements ImportFilter {

    static final String SEPARATOR = " · ";

    private final AccountRepository accounts;
    private final AmazonOrderRepository orders;

    public AmazonPaymentFilter(AccountRepository accounts, AmazonOrderRepository orders) {
        this.accounts = accounts;
        this.orders = orders;
    }

    @Override
    public String id() {
        return "amazon-payments";
    }

    @Override
    public String name() {
        return "Amazon-Artikel bei Zahlungen";
    }

    @Override
    public int apply(List<FilterableBooking> bookings, ImportFilterContext context) {
        Account account = accounts.findById(context.accountId()).orElse(null);
        if (account == null || account.getBankAccess().isAmazon() || bookings.isEmpty()) {
            return 0;
        }
        Map<FilterableBooking, List<String>> idsByBooking = new HashMap<>();
        for (FilterableBooking booking : bookings) {
            if (!booking.purposeEdited()) {
                List<String> ids = orderIds(booking);
                if (!ids.isEmpty()) {
                    idsByBooking.put(booking, ids);
                }
            }
        }
        Set<String> ids = AmazonArticles.allIds(idsByBooking.values());
        if (ids.isEmpty()) {
            return 0;
        }
        Map<String, AmazonOrder> byId = new HashMap<>();
        orders.findByOrderIdIn(ids).forEach(order -> byId.putIfAbsent(order.getOrderId(), order));
        int changed = 0;
        for (Map.Entry<FilterableBooking, List<String>> entry : idsByBooking.entrySet()) {
            FilterableBooking booking = entry.getKey();
            String articles = AmazonArticles.describe(entry.getValue(), byId, booking.amount());
            if (articles.isEmpty()) {
                continue;
            }
            String current = booking.displayPurpose();
            if (current != null && current.startsWith(articles)) {
                continue; // schon ergänzt (Lauf ohne „Verwendungszweck aufbereiten“ davor)
            }
            booking.setDisplayPurpose(current == null || current.isBlank() ? articles
                    : articles + SEPARATOR + current);
            changed++;
        }
        return changed;
    }

    /** Bestellnummern im Original des Zwecks (MT940-Zeilen ohne zerrissene Nummern verbunden, sonst wie gespeichert). */
    public static List<String> orderIds(FilterableBooking booking) {
        List<String> lines = booking.purposeLines();
        String text = lines == null ? booking.purpose() : SepaPurpose.joinLines(lines);
        List<String> ids = AmazonArticles.orderIds(text);
        return ids.isEmpty() && lines != null ? AmazonArticles.orderIds(booking.purpose()) : ids;
    }
}
