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
        assertThat(totals.incoming()).containsOnlyKeys("EUR");
        assertThat(BookingTotals.amount(totals.incoming(), "EUR")).isEqualByComparingTo("3200.00");
        assertThat(BookingTotals.amount(totals.outgoing(), "EUR")).isEqualByComparingTo("-953.50");
        assertThat(BookingTotals.amount(totals.sum(), "EUR")).isEqualByComparingTo("2246.50");
        assertThat(totals.format(totals.sum())).isEqualTo("2.246,50 €");
        BookingTotals empty = BookingTotals.of(List.of());
        assertThat(empty.sum()).isEmpty();
        assertThat(empty.format(empty.sum())).isEqualTo("0,00 €");
    }

    @Test
    void summenJeWaehrungGetrennt() {
        List<BookingRow> rows = new java.util.ArrayList<>(ALL);
        rows.add(new BookingRow(9, LocalDate.of(2026, 12, 6), null, new BigDecimal("-20.00"), "USD",
                "Musterladen", null, "Kauf", null, null, null, null, null, false));
        rows.add(new BookingRow(10, LocalDate.of(2026, 12, 6), null, new BigDecimal("5.00"), null,
                "Erika Beispiel", null, "Rückzahlung", null, null, null, null, null, false));

        BookingTotals totals = BookingTotals.of(rows, "EUR");

        assertThat(totals.count()).isEqualTo(5);
        assertThat(BookingTotals.amount(totals.sum(), "EUR")).isEqualByComparingTo("2251.50");
        assertThat(BookingTotals.amount(totals.outgoing(), "USD")).isEqualByComparingTo("-20.00");
        assertThat(totals.format(totals.sum())).startsWith("2.251,50 € + ").contains("20,00");
    }

    @Test
    void vormerkungenZaehlenGetrennt() {
        BookingRow pending = new BookingRow(0, LocalDate.of(2026, 12, 7), null, new BigDecimal("-12.80"), "EUR",
                "Bäckerei", null, "Kartenzahlung", null, null, null, null, null, true);
        List<BookingRow> rows = new java.util.ArrayList<>(ALL);
        rows.add(pending);

        BookingTotals totals = BookingTotals.of(rows);

        assertThat(totals.count()).isEqualTo(3);
        assertThat(BookingTotals.amount(totals.sum(), "EUR")).isEqualByComparingTo("2246.50");
        assertThat(totals.pendingCount()).isEqualTo(1);
        assertThat(BookingTotals.amount(totals.pendingSum(), "EUR")).isEqualByComparingTo("-12.80");
        assertThat(BookingFilter.NONE.withText("bäckerei").test(pending)).isTrue();
    }

    @Test
    void suchtextFindetEmailDerGegenpartei() {
        BookingRow shop = new BookingRow(11, LocalDate.of(2026, 12, 10), null, new BigDecimal("-9.99"), "USD",
                "示例商店", null, null, null, null, null, null, null, false, null, null,
                "billing@musterdienst.example");

        assertThat(BookingFilter.NONE.withText("Musterdienst").test(shop)).isTrue();
        assertThat(BookingFilter.NONE.withText("anderer").test(shop)).isFalse();
    }
}
