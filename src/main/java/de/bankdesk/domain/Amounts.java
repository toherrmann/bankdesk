package de.bankdesk.domain;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.text.DecimalFormat;
import java.text.DecimalFormatSymbols;
import java.util.Locale;

/** Geldbeträge lesen und anzeigen (deutsche Schreibweise). Beträge sind immer {@link BigDecimal}. */
public final class Amounts {

    private Amounts() {
    }

    /**
     * Liest einen Betrag wie "1.234,56", "12,5" oder "-3,50". Ein angehängtes "€" wird ignoriert.
     * Ergebnis hat zwei Nachkommastellen.
     *
     * @throws IllegalArgumentException bei ungültiger Eingabe oder mehr als zwei Nachkommastellen
     */
    public static BigDecimal parse(String text) {
        String value = text == null ? "" : text.replace("€", "").replaceAll("\\s", "");
        if (!value.matches("-?(\\d{1,3}(\\.\\d{3})+|\\d+)(,\\d{1,2})?")) {
            throw new IllegalArgumentException("Der Betrag ist ungültig: „" + (text == null ? "" : text.trim()) + "“.");
        }
        return new BigDecimal(value.replace(".", "").replace(',', '.')).setScale(2, RoundingMode.UNNECESSARY);
    }

    /** "-1.234,50 €" für EUR, sonst mit ISO-Code, z. B. "10,00 USD". Leer bei {@code null}. */
    public static String format(BigDecimal amount, String currency) {
        if (amount == null) {
            return "";
        }
        DecimalFormat format = new DecimalFormat("#,##0.00", DecimalFormatSymbols.getInstance(Locale.GERMANY));
        String symbol = currency == null || currency.isBlank() || "EUR".equals(currency) ? "€" : currency;
        return format.format(amount) + " " + symbol;
    }
}
