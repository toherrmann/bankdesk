package de.bankdesk.service.filter;

import de.bankdesk.domain.BookingEntry;
import org.junit.jupiter.api.Test;

import java.util.ArrayList;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class ImportFilterChainTest {

    private static final ImportFilterContext CONTEXT = new ImportFilterContext(1L, ImportFilterContext.Trigger.BANK);

    private record Recording(String id, List<String> calls, boolean fail) implements ImportFilter {
        @Override
        public String name() {
            return id;
        }

        @Override
        public void apply(List<FilterableBooking> bookings, ImportFilterContext context) {
            calls.add(id);
            if (fail) {
                throw new IllegalStateException("kaputt");
            }
            bookings.forEach(b -> b.setLedgerAccountNumber(b.ledgerAccountNumber() == null ? "1" : b.ledgerAccountNumber() + "1"));
        }
    }

    @Test
    void wendetFilterInReihenfolgeAnUndUeberspringtFehler() {
        List<String> calls = new ArrayList<>();
        ImportFilterChain chain = new ImportFilterChain(List.of(new Recording("a", calls, false),
                new Recording("b", calls, true), new Recording("c", calls, false)));
        BookingEntry entry = new BookingEntry();

        chain.apply(List.of(entry), CONTEXT);

        assertThat(calls).containsExactly("a", "b", "c");
        assertThat(entry.getLedgerAccountNumber()).isEqualTo("11");
    }

    @Test
    void ohneUmsaetzeLaeuftKeinFilter() {
        List<String> calls = new ArrayList<>();
        new ImportFilterChain(List.of(new Recording("a", calls, false))).apply(List.of(), CONTEXT);

        assertThat(calls).isEmpty();
    }
}
