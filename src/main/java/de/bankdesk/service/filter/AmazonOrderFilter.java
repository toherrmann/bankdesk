package de.bankdesk.service.filter;

import de.bankdesk.bank.amazon.Mojibake;
import de.bankdesk.domain.Account;
import de.bankdesk.domain.AmazonOrder;
import de.bankdesk.domain.AmazonOrderItem;
import de.bankdesk.repo.AccountRepository;
import de.bankdesk.repo.AmazonOrderRepository;
import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.stream.Collectors;

/**
 * Import-Filter „Amazon-Artikel“: setzt bei Umsätzen eines Amazon-Kontos die Artikel der Bestellung als aufbereiteten
 * Verwendungszweck, z. B. „2× Kopierpapier A4; Bürolampe LED“ (Erstattungen mit „Erstattung: “ davor). Läuft nach
 * „Verwendungszweck aufbereiten“ und vor den Regeln, damit diese auf Artikel reagieren können (z. B. „Zweck enthält
 * Druckerpatrone → 4930“). Die Bestellungen speichert der Abruf vorher ({@code AmazonOrderStore}); Umsätze ohne
 * bekannte Bestellung und von Hand bearbeitete Zwecke bleiben unverändert.
 */
@Component
@Order(20)
public class AmazonOrderFilter implements ImportFilter {

    private final AccountRepository accounts;
    private final AmazonOrderRepository orders;

    public AmazonOrderFilter(AccountRepository accounts, AmazonOrderRepository orders) {
        this.accounts = accounts;
        this.orders = orders;
    }

    @Override
    public String id() {
        return "amazon-orders";
    }

    @Override
    public String name() {
        return "Amazon-Artikel";
    }

    @Override
    public int apply(List<FilterableBooking> bookings, ImportFilterContext context) {
        Account account = accounts.findById(context.accountId()).orElse(null);
        if (account == null || !account.getBankAccess().isAmazon() || bookings.isEmpty()) {
            return 0;
        }
        Set<String> ids = bookings.stream().flatMap(b -> orderIds(b).stream()).collect(Collectors.toSet());
        if (ids.isEmpty()) {
            return 0;
        }
        Map<String, AmazonOrder> byId = new HashMap<>();
        orders.findByBankAccessIdAndOrderIdIn(account.getBankAccess().getId(), ids)
                .forEach(order -> byId.put(order.getOrderId(), order));
        int changed = 0;
        for (FilterableBooking booking : bookings) {
            if (booking.purposeEdited()) {
                continue;
            }
            String articles = orderIds(booking).stream().map(byId::get).filter(Objects::nonNull)
                    .flatMap(order -> order.getItems().stream()).map(AmazonOrderFilter::article)
                    .collect(Collectors.joining("; "));
            if (articles.isEmpty()) {
                continue;
            }
            String text = booking.amount() != null && booking.amount().signum() > 0 ? "Erstattung: " + articles
                    : articles;
            if (!text.equals(booking.displayPurpose())) {
                booking.setDisplayPurpose(text);
                changed++;
            }
        }
        return changed;
    }

    /** Mit Reparatur der Kodierung, auch für Titel, die vor der Reparatur im Abruf gespeichert wurden. */
    private static String article(AmazonOrderItem item) {
        String title = Mojibake.repair(item.title());
        return item.quantity() > 1 ? item.quantity() + "× " + title : title;
    }

    private static List<String> orderIds(FilterableBooking booking) {
        String reference = booking.bankReference();
        if (reference == null || reference.isBlank()) {
            return List.of();
        }
        return Arrays.stream(reference.split(",")).map(String::strip).filter(id -> !id.isEmpty()).toList();
    }
}
