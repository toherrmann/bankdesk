package de.bankdesk.service.filter;

import de.bankdesk.domain.BookingEntry;
import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class PurposeCleanupFilterTest {

    private static final ImportFilterContext CONTEXT = new ImportFilterContext(1L, ImportFilterContext.Trigger.BANK);

    private final PurposeCleanupFilter filter = new PurposeCleanupFilter();

    private int apply(BookingEntry... entries) {
        return filter.apply(List.of(entries).stream().map(FilterableBooking::new).toList(), CONTEXT);
    }

    @Test
    void bereitetAufUndNimmtZeilenWennVorhanden() {
        BookingEntry fromLines = new BookingEntry();
        fromLines.setPurpose("EREF+NOTPROVIDED SVWZ+Miete Dezember 2026 Wo hnung 3 MREF+M-1");
        fromLines.setPurposeLines("EREF+NOTPROVIDED\nSVWZ+Miete Dezember 2026 Wo\nhnung 3\nMREF+M-1");
        BookingEntry plain = new BookingEntry();
        plain.setPurpose("Gehalt Dezember");

        assertThat(apply(fromLines, plain)).isEqualTo(2);

        assertThat(fromLines.getDisplayPurpose()).isEqualTo("Miete Dezember 2026 Wohnung 3");
        assertThat(fromLines.getMandateRef()).isEqualTo("M-1");
        assertThat(fromLines.getEndToEndRef()).isNull();
        assertThat(fromLines.getPurpose()).as("Original bleibt (Fingerprint)")
                .isEqualTo("EREF+NOTPROVIDED SVWZ+Miete Dezember 2026 Wo hnung 3 MREF+M-1");
        assertThat(plain.getDisplayPurpose()).isEqualTo("Gehalt Dezember");
    }

    @Test
    void zweiterLaufAendertNichts() {
        BookingEntry entry = new BookingEntry();
        entry.setPurpose("KREF+K-1 SVWZ+Beitrag");

        assertThat(apply(entry)).isEqualTo(1);
        assertThat(apply(entry)).isZero();
        assertThat(entry.getCustomerRef()).isEqualTo("K-1");
    }
}
