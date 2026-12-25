package de.bankdesk.service;

import de.bankdesk.bank.amazon.AmazonOrderData;
import de.bankdesk.domain.AmazonOrder;
import de.bankdesk.domain.AmazonOrderItem;
import de.bankdesk.domain.BankAccess;
import de.bankdesk.repo.AmazonOrderRepository;
import org.springframework.stereotype.Component;

import java.time.Clock;
import java.time.LocalDateTime;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import java.util.stream.Collectors;

/**
 * Speichert die Amazon-Bestellungen eines Abrufs je Zugang: neue werden angelegt, vorhandene mit den neuen Angaben
 * ersetzt (Artikel, Summe, Status). Läuft in der Transaktion des Aufrufers ({@code AccountSyncService}), vor den
 * Umsätzen, damit der Import-Filter die Artikel schon findet.
 */
@Component
public class AmazonOrderStore {

    private final AmazonOrderRepository repository;
    private final AmazonPaymentMatcher matcher;
    private final Clock clock;

    public AmazonOrderStore(AmazonOrderRepository repository, AmazonPaymentMatcher matcher, Clock clock) {
        this.repository = repository;
        this.matcher = matcher;
        this.clock = clock;
    }

    /**
     * Speichert die Bestellungen und ergänzt danach ihre Artikel bei Umsätzen anderer Konten, in denen ihre
     * Bestellnummer steht ({@link AmazonPaymentMatcher}).
     *
     * @return Anzahl neuer Bestellungen
     */
    public int store(BankAccess access, List<AmazonOrderData> orders) {
        if (orders.isEmpty()) {
            return 0;
        }
        Map<String, AmazonOrder> existing = repository.findByBankAccessIdAndOrderIdIn(access.getId(),
                        orders.stream().map(AmazonOrderData::orderId).toList()).stream()
                .collect(Collectors.toMap(AmazonOrder::getOrderId, Function.identity()));
        LocalDateTime now = LocalDateTime.now(clock);
        int added = 0;
        for (AmazonOrderData data : orders) {
            AmazonOrder order = existing.get(data.orderId());
            if (order == null) {
                order = new AmazonOrder();
                order.setBankAccess(access);
                order.setOrderId(data.orderId());
                added++;
            }
            order.setOrderDate(data.orderDate());
            order.setTotal(data.total());
            order.setCurrency(data.currency());
            order.setStatus(cut(data.status(), 255));
            order.setFetchedAt(now);
            order.getItems().clear();
            for (AmazonOrderData.Item item : data.items()) {
                order.getItems().add(new AmazonOrderItem(cut(item.title(), 1000), Math.max(1, item.quantity())));
            }
            repository.save(order);
        }
        repository.flush();
        matcher.rematch(orders.stream().map(AmazonOrderData::orderId).collect(Collectors.toSet()));
        return added;
    }

    private static String cut(String value, int max) {
        return value == null || value.length() <= max ? value : value.substring(0, max);
    }
}
