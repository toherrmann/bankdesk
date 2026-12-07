package de.bankdesk.service;

import de.bankdesk.service.BookingFilter.Direction;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class BookingFilterTest {

    private static final BookingRow GEHALT = row(1, "2026-11-01", "3200.00", "Arbeitgeber GmbH", "Gehalt November");
    private static final BookingRow MIETE = row(2, "2026-11-03", "-950.00", "Hausverwaltung Schmidt", "Miete");
    private static final BookingRow KAFFEE = row(3, "2026-11-10", "-3.50", "Café Bohne", "Kartenzahlung");
    private static final List<BookingRow> ALL = List.of(GEHALT, MIETE, KAFFEE);

    private static BookingRow row(long id, String date, String amount, String counterparty, String purpose) {
        LocalDate day = LocalDate.parse(date);
        return new BookingRow(id, day, day, new BigDecimal(amount), "EUR", counterparty, null, purpose, null, null, null, null, null);
    }

    private static List<BookingRow> apply(BookingFilter filter) {
        return ALL.stream().filter(filter).toList();
    }

    @Test
    void leererFilterLaesstAllesDurch() {
        assertThat(BookingFilter.NONE.isEmpty()).isTrue();
        assertThat(apply(BookingFilter.NONE)).containsExactlyElementsOf(ALL);
    }

    @Test
    void filtertNachZeitraumEinschliesslichDerGrenzen() {
        BookingFilter filter = BookingFilter.NONE
                .withFrom(LocalDate.parse("2026-11-03"))
                .withTo(LocalDate.parse("2026-11-10"));

        assertThat(apply(filter)).containsExactly(MIETE, KAFFEE);
        assertThat(filter.isEmpty()).isFalse();
    }

    @Test
    void betragVonBisGiltFuerDenBetragOhneVorzeichen() {
        BookingFilter filter = BookingFilter.NONE
                .withMinAmount(new BigDecimal("3.50"))
                .withMaxAmount(new BigDecimal("1000"));

        assertThat(apply(filter)).containsExactly(MIETE, KAFFEE);
    }

    @Test
    void suchtextFindetGegenparteiUndVerwendungszweckOhneGrossKleinschreibung() {
        assertThat(apply(BookingFilter.NONE.withText("schmidt"))).containsExactly(MIETE);
        assertThat(apply(BookingFilter.NONE.withText("NOVEMBER"))).containsExactly(GEHALT);
        assertThat(apply(BookingFilter.NONE.withText("  café  "))).containsExactly(KAFFEE);
        assertThat(apply(BookingFilter.NONE.withText("   "))).containsExactlyElementsOf(ALL);
    }

    @Test
    void filtertNachRichtung() {
        assertThat(apply(BookingFilter.NONE.withDirection(Direction.INCOMING))).containsExactly(GEHALT);
        assertThat(apply(BookingFilter.NONE.withDirection(Direction.OUTGOING))).containsExactly(MIETE, KAFFEE);
        assertThat(apply(BookingFilter.NONE.withDirection(Direction.ALL))).containsExactlyElementsOf(ALL);
    }

    @Test
    void kriterienWerdenKombiniert() {
        BookingFilter filter = BookingFilter.NONE
                .withDirection(Direction.OUTGOING)
                .withText("a")
                .withMaxAmount(new BigDecimal("10"));

        assertThat(apply(filter)).containsExactly(KAFFEE);
    }

    @Test
    void summenTrennenEingaengeUndAusgaenge() {
        BookingTotals totals = BookingTotals.of(ALL);

        assertThat(totals.count()).isEqualTo(3);
        assertThat(totals.incoming()).isEqualByComparingTo("3200.00");
        assertThat(totals.outgoing()).isEqualByComparingTo("-953.50");
        assertThat(totals.sum()).isEqualByComparingTo("2246.50");
        assertThat(BookingTotals.of(List.of()).sum()).isEqualByComparingTo("0");
    }

    @Test
    void vormerkungenZaehlenGetrennt() {
        BookingRow pending = new BookingRow(0, LocalDate.of(2026, 12, 7), null, new BigDecimal("-12.80"), "EUR",
                "Bäckerei", null, "Kartenzahlung", null, null, null, null, null, true);
        List<BookingRow> rows = new java.util.ArrayList<>(ALL);
        rows.add(pending);

        BookingTotals totals = BookingTotals.of(rows);

        assertThat(totals.count()).isEqualTo(3);
        assertThat(totals.sum()).isEqualByComparingTo("2246.50");
        assertThat(totals.pendingCount()).isEqualTo(1);
        assertThat(totals.pendingSum()).isEqualByComparingTo("-12.80");
        assertThat(BookingFilter.NONE.withText("bäckerei").test(pending)).isTrue();
    }
}
