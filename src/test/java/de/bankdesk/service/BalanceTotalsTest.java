package de.bankdesk.service;

import de.bankdesk.bank.BankJobs;
import org.junit.jupiter.api.Test;

import java.math.BigDecimal;
import java.util.List;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class BalanceTotalsTest {

    private static AccountView account(String currency, String balance, Set<String> jobs) {
        return new AccountView(1L, 1L, "Testbank", "Konto", "Konto", null, null, currency, null,
                balance == null ? null : new BigDecimal(balance), null, null, null, null, jobs, "123");
    }

    private static AccountView giro(String balance) {
        return account("EUR", balance, Set.of(BankJobs.BALANCE, BankJobs.BOOKINGS));
    }

    private static AccountView depot(String balance) {
        return account("EUR", balance, Set.of(BankJobs.DEPOT_LIST));
    }

    @Test
    void ohneKontenSummeNull() {
        BalanceTotals totals = BalanceTotals.of(List.of());

        assertThat(totals.text()).isEqualTo("Summe der Salden 0,00 €");
        assertThat(totals.negative()).isFalse();
    }

    @Test
    void summeUeberAlleKontenAuchNegative() {
        BalanceTotals totals = BalanceTotals.of(List.of(giro("2246.50"), giro("-12.00"), giro("1000000.00")));

        assertThat(totals.total()).containsExactly(java.util.Map.entry("EUR", new BigDecimal("1002234.50")));
        assertThat(totals.text()).isEqualTo("Summe der Salden 1.002.234,50 €");
        assertThat(totals.negative()).isFalse();
    }

    @Test
    void negativeSumme() {
        BalanceTotals totals = BalanceTotals.of(List.of(giro("10.00"), giro("-110.50")));

        assertThat(totals.text()).isEqualTo("Summe der Salden -100,50 €");
        assertThat(totals.negative()).isTrue();
    }

    @Test
    void depotsGetrenntAusgewiesen() {
        BalanceTotals totals = BalanceTotals.of(List.of(giro("1000.00"), depot("500.25")));

        assertThat(totals.text()).isEqualTo("Konten 1.000,00 €   ·   Depots 500,25 €   ·   Summe 1.500,25 €");
    }

    @Test
    void waehrungenWerdenNichtZusammengerechnet() {
        BalanceTotals totals = BalanceTotals.of(List.of(account("USD", "10.00", null), giro("5.00"),
                account("CHF", "3.00", null), giro("1.00")));

        assertThat(totals.text()).isEqualTo("Summe der Salden 6,00 € + 3,00 CHF + 10,00 USD");
    }

    @Test
    void ohneWaehrungGiltEuro() {
        BalanceTotals totals = BalanceTotals.of(List.of(account(null, "7.00", null), giro("1.00")));

        assertThat(totals.text()).isEqualTo("Summe der Salden 8,00 €");
    }

    @Test
    void kontenOhneSaldoWerdenGezaehlt() {
        assertThat(BalanceTotals.of(List.of(giro("1.00"), giro(null))).text())
                .isEqualTo("Summe der Salden 1,00 €   ·   1 Konto ohne Saldo");
        assertThat(BalanceTotals.of(List.of(giro(null), depot(null))).text())
                .isEqualTo("Summe der Salden 0,00 €   ·   2 Konten ohne Saldo");
    }
}
