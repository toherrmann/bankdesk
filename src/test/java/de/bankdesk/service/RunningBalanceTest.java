package de.bankdesk.service;

import de.bankdesk.service.RunningBalance.Booking;
import de.bankdesk.service.RunningBalance.Source;
import de.bankdesk.service.RunningBalance.Value;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;
import java.util.Map;

import static org.assertj.core.api.Assertions.assertThat;

class RunningBalanceTest {

    private static final LocalDate DAY = LocalDate.of(2026, 12, 1);

    private static Booking booking(long id, int dayOffset, String amount, String bankBalance) {
        return new Booking(id, DAY.plusDays(dayOffset), new BigDecimal(amount),
                bankBalance == null ? null : new BigDecimal(bankBalance));
    }

    private static void assertValue(Value value, String amount, Source source) {
        assertThat(value.amount()).isEqualByComparingTo(amount);
        assertThat(value.source()).isEqualTo(source);
    }

    @Test
    void nimmtDieSaldenDerBank() {
        Map<Long, Value> result = RunningBalance.compute(List.of(
                booking(1, 0, "100.00", "1100.00"),
                booking(2, 1, "-50.00", "1050.00")), new BigDecimal("999.99"));

        assertValue(result.get(1L), "1100.00", Source.BANK);
        assertValue(result.get(2L), "1050.00", Source.BANK);
    }

    @Test
    void rechnetVomBankwertVorwaertsUndRueckwaerts() {
        Map<Long, Value> result = RunningBalance.compute(List.of(
                booking(3, 2, "-20.00", null),
                booking(1, 0, "100.00", null),
                booking(2, 1, "-50.00", "1050.00")), null);

        assertValue(result.get(1L), "1100.00", Source.CALCULATED);
        assertValue(result.get(2L), "1050.00", Source.BANK);
        assertValue(result.get(3L), "1030.00", Source.CALCULATED);
    }

    @Test
    void rechnetOhneBankwerteVomKontosaldoZurueck() {
        Map<Long, Value> result = RunningBalance.compute(List.of(
                booking(1, 0, "100.00", null),
                booking(2, 1, "-50.00", null)), new BigDecimal("500.00"));

        assertValue(result.get(2L), "500.00", Source.CALCULATED);
        assertValue(result.get(1L), "550.00", Source.CALCULATED);
    }

    @Test
    void ohneBankwerteUndKontosaldoGibtEsKeinenSaldo() {
        Map<Long, Value> result = RunningBalance.compute(List.of(booking(1, 0, "100.00", null)), null);

        assertThat(result).isEmpty();
    }

    @Test
    void erkenntLueckeZwischenZweiBankwerten() {
        Map<Long, Value> result = RunningBalance.compute(List.of(
                booking(1, 0, "100.00", "1100.00"),
                // dazwischen fehlt eine Buchung über -500,00
                booking(2, 5, "-50.00", "550.00")), null);

        assertValue(result.get(1L), "1100.00", Source.BANK);
        assertValue(result.get(2L), "550.00", Source.GAP);
        assertThat(result.get(2L).calculated()).isEqualByComparingTo("1050.00");
    }

    @Test
    void ordnetGleicheTageNachId() {
        Map<Long, Value> result = RunningBalance.compute(List.of(
                booking(5, 0, "-3.50", "96.50"),
                booking(4, 0, "100.00", "100.00")), null);

        assertValue(result.get(4L), "100.00", Source.BANK);
        assertValue(result.get(5L), "96.50", Source.BANK);
    }

    @Test
    void nachgeholteBuchungInnerhalbDesTagesIstKeineLuecke() {
        // Die Bank ordnet die später gespeicherte Buchung 3 vor Buchung 2 ein.
        Map<Long, Value> result = RunningBalance.compute(List.of(
                booking(1, 0, "100.00", "100.00"),
                booking(2, 1, "-20.00", "70.00"),
                booking(3, 1, "-10.00", "90.00")), null);

        assertValue(result.get(2L), "70.00", Source.BANK);
        assertValue(result.get(3L), "90.00", Source.BANK);
    }
}
