package de.bankdesk.service;

import de.bankdesk.domain.Amounts;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.TreeMap;

/**
 * Summenzeile des Bereichs "Konten": Summe der Salden der angezeigten Konten, je Währung getrennt (Beträge
 * verschiedener Währungen werden nie zusammengerechnet). Depots (Saldo = Depotwert) zählen mit, stehen aber
 * zusätzlich getrennt in {@code depots}; {@code accounts} sind alle übrigen Konten (auch Kreditkarten).
 * Die Maps sind nach Währung sortiert. Konten ohne Saldo (noch nicht abgerufen oder laut UPD ohne Saldoabruf)
 * zählen in {@code withoutBalance}.
 */
public record BalanceTotals(Map<String, BigDecimal> accounts, Map<String, BigDecimal> depots,
                            Map<String, BigDecimal> total, int withoutBalance) {

    private static final String EUR = "EUR";

    public static BalanceTotals of(Collection<AccountView> views) {
        Map<String, BigDecimal> accounts = new TreeMap<>();
        Map<String, BigDecimal> depots = new TreeMap<>();
        Map<String, BigDecimal> total = new TreeMap<>();
        int withoutBalance = 0;
        for (AccountView view : views) {
            if (view.balance() == null) {
                withoutBalance++;
                continue;
            }
            String currency = view.currency() == null || view.currency().isBlank() ? EUR : view.currency();
            (view.isDepot() ? depots : accounts).merge(currency, view.balance(), BigDecimal::add);
            total.merge(currency, view.balance(), BigDecimal::add);
        }
        return new BalanceTotals(Collections.unmodifiableMap(accounts), Collections.unmodifiableMap(depots),
                Collections.unmodifiableMap(total), withoutBalance);
    }

    /**
     * Text der Summenzeile, z. B. {@code Konten 1.000,00 €   ·   Depots 500,00 €   ·   Summe 1.500,00 €}; ohne
     * Depots nur die Summe. Euro zuerst, weitere Währungen mit {@code +} angehängt.
     */
    public String text() {
        List<String> parts = new ArrayList<>();
        if (!depots.isEmpty()) {
            parts.add("Konten " + format(accounts));
            parts.add("Depots " + format(depots));
        }
        parts.add((depots.isEmpty() ? "Summe der Salden " : "Summe ") + format(total));
        if (withoutBalance > 0) {
            parts.add(withoutBalance == 1 ? "1 Konto ohne Saldo" : withoutBalance + " Konten ohne Saldo");
        }
        return String.join("   ·   ", parts);
    }

    /** Ist die Euro-Summe (sonst die erste Währung) negativ? */
    public boolean negative() {
        BigDecimal main = total.getOrDefault(EUR, total.values().stream().findFirst().orElse(BigDecimal.ZERO));
        return main.signum() < 0;
    }

    private static String format(Map<String, BigDecimal> sums) {
        if (sums.isEmpty()) {
            return Amounts.format(BigDecimal.ZERO.setScale(2), EUR);
        }
        List<String> parts = new ArrayList<>();
        if (sums.containsKey(EUR)) {
            parts.add(Amounts.format(sums.get(EUR), EUR));
        }
        sums.forEach((currency, sum) -> {
            if (!EUR.equals(currency)) {
                parts.add(Amounts.format(sum, currency));
            }
        });
        return String.join(" + ", parts);
    }
}
