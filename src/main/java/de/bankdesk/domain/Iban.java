package de.bankdesk.domain;

import java.math.BigInteger;
import java.util.Locale;
import java.util.Map;

/**
 * Eine geprüfte IBAN (normalisiert: ohne Leerzeichen, Großbuchstaben). Geprüft werden Zeichen,
 * Länge (für bekannte Länder) und die Prüfziffer nach ISO 13616 (Modulo 97).
 */
public record Iban(String value) {

    /** IBAN-Längen der SEPA-Länder, die hier am häufigsten vorkommen. Andere Länder: 15–34 Zeichen. */
    private static final Map<String, Integer> LENGTHS = Map.ofEntries(
            Map.entry("DE", 22), Map.entry("AT", 20), Map.entry("CH", 21), Map.entry("NL", 18),
            Map.entry("BE", 16), Map.entry("FR", 27), Map.entry("IT", 27), Map.entry("ES", 24),
            Map.entry("LU", 20), Map.entry("GB", 22), Map.entry("DK", 18), Map.entry("PL", 28),
            Map.entry("CZ", 24), Map.entry("IE", 22), Map.entry("PT", 25), Map.entry("SE", 24));

    private static final BigInteger NINETY_SEVEN = BigInteger.valueOf(97);

    public Iban {
        if (!isValid(value)) {
            throw new IllegalArgumentException("Die IBAN ist ungültig (Länge oder Prüfziffer stimmt nicht).");
        }
        value = normalize(value);
    }

    public static Iban parse(String text) {
        return new Iban(text);
    }

    public static boolean isValid(String text) {
        String iban = normalize(text);
        if (!iban.matches("[A-Z]{2}[0-9]{2}[A-Z0-9]{11,30}")) {
            return false;
        }
        Integer expected = LENGTHS.get(iban.substring(0, 2));
        if (expected != null && iban.length() != expected) {
            return false;
        }
        return checksum(iban.substring(4) + iban.substring(0, 4)) == 1;
    }

    /** Berechnet die IBAN für eine deutsche Bankleitzahl und Kontonummer. */
    public static Iban german(String bankCode, String accountNumber) {
        String bban = bankCode + "0".repeat(Math.max(0, 10 - accountNumber.length())) + accountNumber;
        int check = 98 - checksum(bban + "DE00");
        return new Iban("DE%02d%s".formatted(check, bban));
    }

    /** Vierergruppen für die Anzeige, z. B. "DE89 3704 0044 0532 0130 00". */
    public String formatted() {
        return format(value);
    }

    /** Formatiert beliebigen Text wie eine IBAN, auch wenn er ungültig ist (für die Anzeige). */
    public static String format(String text) {
        String iban = normalize(text);
        StringBuilder result = new StringBuilder();
        for (int i = 0; i < iban.length(); i++) {
            if (i > 0 && i % 4 == 0) {
                result.append(' ');
            }
            result.append(iban.charAt(i));
        }
        return result.toString();
    }

    public static String normalize(String text) {
        return text == null ? "" : text.replaceAll("\\s", "").toUpperCase(Locale.ROOT);
    }

    private static int checksum(String rearranged) {
        StringBuilder digits = new StringBuilder();
        for (char c : rearranged.toCharArray()) {
            digits.append(Character.isDigit(c) ? String.valueOf(c) : String.valueOf(c - 'A' + 10));
        }
        return new BigInteger(digits.toString()).mod(NINETY_SEVEN).intValue();
    }

    @Override
    public String toString() {
        return formatted();
    }
}
