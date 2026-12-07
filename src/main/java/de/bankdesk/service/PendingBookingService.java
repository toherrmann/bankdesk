package de.bankdesk.service;

import de.bankdesk.bank.SyncResult.BookingData;
import org.springframework.stereotype.Service;

import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Vorgemerkte Umsätze je Konto, nur im Speicher. Vormerkungen ändern sich bis zur Buchung noch (Betrag, Text,
 * Datum) und haben keinen stabilen Schlüssel; gespeichert würden sie zu Duplikaten, sobald die Bank sie
 * gebucht liefert. Deshalb ersetzt jeder Umsatzabruf die Vormerkungen eines Kontos vollständig; nach einem
 * Neustart fehlen sie bis zum nächsten Abruf.
 *
 * <p>Geschrieben wird im Hintergrund-Thread des Abrufs, gelesen im FX-Thread; daher eine
 * {@link ConcurrentHashMap} mit unveränderlichen Listen.
 */
@Service
public class PendingBookingService {

    private final Map<Long, List<BookingRow>> pending = new ConcurrentHashMap<>();

    /** Ersetzt die Vormerkungen eines Kontos; Einträge ohne Datum oder Betrag werden übergangen. */
    public void replace(long accountId, List<BookingData> bookings, String accountCurrency) {
        List<BookingRow> rows = bookings.stream()
                .filter(b -> b.bookingDate() != null && b.amount() != null)
                .map(b -> BookingRow.pending(b, accountCurrency))
                .sorted(Comparator.comparing(BookingRow::bookingDate).reversed())
                .toList();
        if (rows.isEmpty()) {
            pending.remove(accountId);
        } else {
            pending.put(accountId, rows);
        }
    }

    /** Vormerkungen des Kontos, neueste zuerst; leer, wenn keine bekannt sind. */
    public List<BookingRow> rows(long accountId) {
        return pending.getOrDefault(accountId, List.of());
    }
}
