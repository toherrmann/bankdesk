package de.bankdesk.ui;

import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.stream.Stream;

/**
 * Land einer Bank für PSD2-Zugänge: die Länder des EWR, in denen Enable Banking Banken anbindet. Anzeige mit
 * deutschem Namen und Code, z. B. „Österreich (AT)“. PayPal führt Enable Banking unter Deutschland.
 */
record Psd2Country(String code) {

    private static final List<String> CODES = List.of("AT", "BE", "BG", "CY", "CZ", "DE", "DK", "EE", "ES", "FI",
            "FR", "GR", "HR", "HU", "IE", "IS", "IT", "LI", "LT", "LU", "LV", "MT", "NL", "NO", "PL", "PT", "RO", "SE",
            "SI", "SK");

    /** Alle Länder, nach deutschem Namen sortiert. */
    static List<Psd2Country> all() {
        return CODES.stream().map(Psd2Country::new)
                .sorted(Comparator.comparing(Psd2Country::name, java.text.Collator.getInstance(Locale.GERMAN)))
                .toList();
    }

    /** Land zum Code aus der Liste, sonst ein eigener Eintrag (z. B. für einen später ergänzten Code). */
    static Psd2Country of(String code) {
        String wanted = code == null ? "" : code.trim().toUpperCase(Locale.ROOT);
        return Stream.concat(all().stream(), Stream.of(new Psd2Country(wanted)))
                .filter(c -> c.code().equals(wanted))
                .findFirst()
                .orElseThrow();
    }

    String name() {
        return Locale.of("", code).getDisplayCountry(Locale.GERMAN);
    }

    @Override
    public String toString() {
        return name() + " (" + code + ")";
    }
}
