package de.bankdesk.service;

import lombok.experimental.UtilityClass;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Laufender Saldo je Umsatz eines Kontos, unabhängig vom Umsatzfilter der Tabelle. Reihenfolge: Buchungstag, dann ID
 * (Speicherreihenfolge = Reihenfolge der Bank).
 * <ul>
 *   <li>Hat die Bank einen Saldo nach der Buchung geliefert, gilt er ({@link Source#BANK}); passt er nicht zum aus dem
 *       Vorgänger gerechneten Wert, fehlen dazwischen Umsätze ({@link Source#GAP}).</li>
 *   <li>Nach einem Bankwert wird vorwärts gerechnet, vor dem ersten rückwärts ({@link Source#CALCULATED}).</li>
 *   <li>Ganz ohne Bankwerte wird vom aktuellen Kontosaldo zurückgerechnet; ohne ihn gibt es keinen Saldo.</li>
 * </ul>
 */
@UtilityClass
public class RunningBalance {

    public enum Source { BANK, CALCULATED, GAP }

    /** Eingabe: gebuchter Umsatz mit dem Saldo laut Bank ({@code null} = nicht geliefert). */
    public record Booking(long id, LocalDate bookingDate, BigDecimal amount, BigDecimal bankBalance) {
    }

    /**
     * Saldo nach der Buchung.
     *
     * @param calculated bei {@link Source#GAP} der aus dem Vorgänger gerechnete Wert, sonst {@code null}
     */
    public record Value(BigDecimal amount, Source source, BigDecimal calculated) {
    }

    /** Ab dieser Abweichung zwischen Bankwert und gerechnetem Wert gilt eine Lücke. */
    private static final BigDecimal TOLERANCE = new BigDecimal("0.01");

    /**
     * @param accountBalance aktueller Saldo des Kontos, nur genutzt, wenn kein Umsatz einen Bankwert hat
     * @return Saldo je Umsatz-ID; leer, wenn sich keiner bestimmen lässt
     */
    private static boolean matches(BigDecimal calculated, BigDecimal bank) {
        return calculated.subtract(bank).abs().compareTo(TOLERANCE) < 0;
    }

    public static Map<Long, Value> compute(List<Booking> bookings, BigDecimal accountBalance) {
        List<Booking> sorted = bookings.stream()
                .sorted(Comparator.comparing(Booking::bookingDate).thenComparingLong(Booking::id))
                .toList();
        Map<Long, Value> result = new HashMap<>();
        if (sorted.isEmpty()) {
            return result;
        }
        int anchor = -1;
        for (int i = 0; i < sorted.size(); i++) {
            if (sorted.get(i).bankBalance() != null) {
                anchor = i;
                break;
            }
        }
        BigDecimal start;
        if (anchor >= 0) {
            start = sorted.get(anchor).bankBalance();
        } else if (accountBalance != null) {
            anchor = sorted.size() - 1;
            start = accountBalance;
        } else {
            return result;
        }

        // Rückwärts bis zum ersten Umsatz
        BigDecimal running = start;
        for (int i = anchor; i >= 0; i--) {
            Booking booking = sorted.get(i);
            boolean bank = i == anchor && booking.bankBalance() != null;
            result.put(booking.id(), new Value(running, bank ? Source.BANK : Source.CALCULATED, null));
            running = running.subtract(booking.amount());
        }
        // Vorwärts nach dem Anker, tageweise: Innerhalb eines Tages kann die Bank eine später nachgeholte Buchung
        // vor schon gespeicherte einordnen. Deshalb kommt zuerst die Buchung, deren Bankwert an den laufenden
        // Saldo anschließt; erst wenn keine passt, fehlt etwas (Lücke).
        running = start;
        int i = anchor + 1;
        while (i < sorted.size()) {
            LocalDate day = sorted.get(i).bookingDate();
            List<Booking> remaining = new ArrayList<>();
            while (i < sorted.size() && sorted.get(i).bookingDate().equals(day)) {
                remaining.add(sorted.get(i++));
            }
            while (!remaining.isEmpty()) {
                Booking next = remaining.getFirst();
                for (Booking candidate : remaining) {
                    if (candidate.bankBalance() != null
                            && matches(running.add(candidate.amount()), candidate.bankBalance())) {
                        next = candidate;
                        break;
                    }
                }
                remaining.remove(next);
                BigDecimal calculated = running.add(next.amount());
                if (next.bankBalance() == null) {
                    running = calculated;
                    result.put(next.id(), new Value(running, Source.CALCULATED, null));
                } else {
                    running = next.bankBalance();
                    result.put(next.id(), matches(calculated, running) ? new Value(running, Source.BANK, null)
                            : new Value(running, Source.GAP, calculated));
                }
            }
        }
        return result;
    }
}
