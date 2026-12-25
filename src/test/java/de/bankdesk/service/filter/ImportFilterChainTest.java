package de.bankdesk.service.filter;

import de.bankdesk.domain.BookingEntry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class ImportFilterChainTest {

    private static final ImportFilterContext CONTEXT = new ImportFilterContext(1L, ImportFilterContext.Trigger.BANK);

    private record Recording(String id, List<String> calls, boolean fail) implements ImportFilter {
        @Override
        public String name() {
            return id;
        }

        @Override
        public int apply(List<FilterableBooking> bookings, ImportFilterContext context) {
            calls.add(id);
            if (fail) {
                throw new IllegalStateException("kaputt");
            }
            bookings.forEach(b -> b.setLedgerAccountNumber(b.ledgerAccountNumber() == null ? "1" : b.ledgerAccountNumber() + "1"));
            return bookings.size();
        }
    }

    @Test
    void wendetFilterInReihenfolgeAnUndUeberspringtFehler() {
        List<String> calls = new ArrayList<>();
        ImportFilterChain chain = new ImportFilterChain(List.of(new Recording("a", calls, false),
                new Recording("b", calls, true), new Recording("c", calls, false)));
        BookingEntry entry = new BookingEntry();

        Map<String, Integer> changed = chain.apply(List.of(entry), CONTEXT);

        assertThat(calls).containsExactly("a", "b", "c");
        // „a“ und „c“ ändern denselben Umsatz: gezählt einmal, beim letzten
        assertThat(changed).containsExactly(Map.entry("a", 0), Map.entry("c", 1));
        assertThat(entry.getLedgerAccountNumber()).isEqualTo("11");
    }

    @Test
    void ohneUmsaetzeLaeuftKeinFilter() {
        List<String> calls = new ArrayList<>();
        new ImportFilterChain(List.of(new Recording("a", calls, false))).apply(List.of(), CONTEXT);

        assertThat(calls).isEmpty();
    }

    /** Setzt den Zweck immer auf denselben Text, wie „Verwendungszweck aufbereiten“ und die Amazon-Artikel. */
    private record Setting(String id, String text) implements ImportFilter {
        @Override
        public String name() {
            return id;
        }

        @Override
        public int apply(List<FilterableBooking> bookings, ImportFilterContext context) {
            bookings.forEach(b -> b.setDisplayPurpose(text));
            return bookings.size();
        }
    }

    @Test
    void filterDieSichAbwechselndUeberschreibenZaehlenBeimErneutenLaufNicht() {
        ImportFilterChain chain = new ImportFilterChain(List.of(new Setting("aufbereiten", "Bestellnr. 302"),
                new Setting("amazon", "Kabel · Bestellnr. 302")));
        BookingEntry entry = new BookingEntry();

        assertThat(chain.apply(List.of(entry), CONTEXT))
                .containsExactly(Map.entry("aufbereiten", 0), Map.entry("amazon", 1));
        assertThat(chain.apply(List.of(entry), CONTEXT))
                .containsExactly(Map.entry("aufbereiten", 0), Map.entry("amazon", 0));
        assertThat(entry.getDisplayPurpose()).isEqualTo("Kabel · Bestellnr. 302");
    }
}
