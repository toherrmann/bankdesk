package de.bankdesk.service.filter;

import de.bankdesk.bank.amazon.Mojibake;
import de.bankdesk.domain.AmazonOrder;
import de.bankdesk.domain.AmazonOrderItem;

import java.math.BigDecimal;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Collectors;

/**
 * Amazon-Bestellnummern in Texten finden und Artikel einer Bestellung als Verwendungszweck beschreiben
 * („2× Kopierpapier A4; Bürolampe LED“, Erstattungen mit „Erstattung: “ davor).
 */
public final class AmazonArticles {

    /**
     * Bestellnummer wie „302-1234567-1234567“ oder digital „D01-1234567-1234567“. Zwischen den Ziffern darf Leerraum
     * stehen: MT940 bricht den Zweck nach 27 Zeichen um, der gespeicherte Zweck verbindet die Zeilen mit Leerzeichen.
     */
    private static final Pattern ORDER_ID = Pattern.compile(
            "(?<![0-9A-Za-z])((?:\\d\\s*){3}|D\\s*(?:\\d\\s*){2})-\\s*((?:\\d\\s*){7})-\\s*((?:\\d\\s*){6}\\d)(?!\\d)");

    private AmazonArticles() {
    }

    /** Bestellnummern im Text, ohne Leerraum und in der Reihenfolge des Textes. */
    public static List<String> orderIds(String text) {
        if (text == null || text.isBlank()) {
            return List.of();
        }
        Set<String> ids = new LinkedHashSet<>();
        Matcher matcher = ORDER_ID.matcher(text);
        while (matcher.find()) {
            ids.add(strip(matcher.group(1)) + "-" + strip(matcher.group(2)) + "-" + strip(matcher.group(3)));
        }
        return List.copyOf(ids);
    }

    /** Bestellnummern aus einer Bankreferenz des Amazon-Kontos („302-…, 302-…“). */
    public static List<String> fromReference(String reference) {
        if (reference == null || reference.isBlank()) {
            return List.of();
        }
        return java.util.Arrays.stream(reference.split(",")).map(String::strip).filter(id -> !id.isEmpty()).toList();
    }

    /**
     * Artikel der Bestellungen zu den Nummern (in deren Reihenfolge, unbekannte fehlen), leer ohne Artikel; mit
     * „Erstattung: “ davor, wenn der Betrag positiv ist.
     */
    public static String describe(List<String> orderIds, Map<String, AmazonOrder> orders, BigDecimal amount) {
        String articles = orderIds.stream().map(orders::get).filter(Objects::nonNull)
                .flatMap(order -> order.getItems().stream()).map(AmazonArticles::article)
                .collect(Collectors.joining("; "));
        if (articles.isEmpty()) {
            return "";
        }
        return amount != null && amount.signum() > 0 ? "Erstattung: " + articles : articles;
    }

    /** Mit Reparatur der Kodierung, auch für Titel, die vor der Reparatur gespeichert wurden. */
    public static String article(AmazonOrderItem item) {
        String title = Mojibake.repair(item.title());
        return item.quantity() > 1 ? item.quantity() + "× " + title : title;
    }

    /** Alle Nummern der Umsätze, für eine Abfrage. */
    static Set<String> allIds(Collection<List<String>> ids) {
        Set<String> all = new LinkedHashSet<>();
        ids.forEach(all::addAll);
        return all;
    }

    private static String strip(String value) {
        return value.replaceAll("\\s", "");
    }
}
