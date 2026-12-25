package de.bankdesk.service;

import de.bankdesk.domain.AmazonOrder;
import de.bankdesk.domain.BookingEntry;
import de.bankdesk.repo.AmazonOrderRepository;
import de.bankdesk.repo.BookingRepository;
import de.bankdesk.service.filter.AmazonArticles;
import de.bankdesk.service.filter.AmazonPaymentFilter;
import de.bankdesk.service.filter.FilterableBooking;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Amazon-Bestellungen zu einem Umsatz für den Detaildialog (Amazon-Konto über die Bankreferenz, sonst über den Zweck). */
@Service
public class AmazonOrderQueryService {

    private final BookingRepository bookings;
    private final AmazonOrderRepository orders;

    public AmazonOrderQueryService(BookingRepository bookings, AmazonOrderRepository orders) {
        this.bookings = bookings;
        this.orders = orders;
    }

    /** Eine Bestellung mit Artikeln (Titel mit Menge, Kodierung repariert). */
    public record AmazonOrderView(String orderId, LocalDate orderDate, BigDecimal total, String currency,
                                  List<String> articles) {
    }

    /** Bestellungen in der Reihenfolge ihrer Nummern im Umsatz; leer bei unbekannten oder Vormerkungen (ID 0). */
    @Transactional(readOnly = true)
    public List<AmazonOrderView> ordersFor(long bookingId) {
        BookingEntry entry = bookingId <= 0 ? null : bookings.findById(bookingId).orElse(null);
        if (entry == null) {
            return List.of();
        }
        boolean amazonAccount = entry.getAccount().getBankAccess().isAmazon();
        List<String> ids = amazonAccount ? AmazonArticles.fromReference(entry.getBankReference())
                : AmazonPaymentFilter.orderIds(new FilterableBooking(entry));
        if (ids.isEmpty()) {
            return List.of();
        }
        List<AmazonOrder> found = amazonAccount
                ? orders.findByBankAccessIdAndOrderIdIn(entry.getAccount().getBankAccess().getId(), ids)
                : orders.findByOrderIdIn(ids);
        Map<String, AmazonOrder> byId = new HashMap<>();
        found.forEach(order -> byId.putIfAbsent(order.getOrderId(), order));
        return ids.stream().map(byId::get).filter(Objects::nonNull)
                .map(order -> new AmazonOrderView(order.getOrderId(), order.getOrderDate(), order.getTotal(),
                        order.getCurrency(), order.getItems().stream().map(AmazonArticles::article).toList()))
                .toList();
    }
}
