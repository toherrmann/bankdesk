package de.bankdesk.service;

import de.bankdesk.domain.Amounts;
import de.bankdesk.domain.Ibans;

import java.math.BigDecimal;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;

/**
 * Gemeinsame Prüfungen der SEPA-Aufträge (Überweisung, Dauerauftrag): Empfänger, IBAN, BIC, Betrag und
 * Verwendungszweck. Jede Methode hängt ihre Fehler an die Liste und gibt den bereinigten Wert zurück.
 */
final class SepaChecks {

    static final int MAX_NAME = 70;
    static final int MAX_PURPOSE = 140;
    static final BigDecimal MAX_AMOUNT = new BigDecimal("999999999.99");

    /** Zeichensatz der Deutschen Kreditwirtschaft für SEPA (Latin plus Umlaute, ß, &amp;, *, $, %). */
    private static final Pattern SEPA_CHARS = Pattern.compile("[A-Za-z0-9 /?:().,'+\\-ÄÖÜäöüß&*$%]*");
    private static final Pattern BIC = Pattern.compile("[A-Z]{6}[A-Z0-9]{2}([A-Z0-9]{3})?");

    private SepaChecks() {
    }

    static String recipientName(String input, List<String> errors) {
        String name = trim(input);
        if (name.isEmpty()) {
            errors.add("Bitte den Namen des Empfängers eingeben.");
        } else if (name.length() > MAX_NAME) {
            errors.add("Der Name des Empfängers darf höchstens " + MAX_NAME + " Zeichen haben.");
        } else if (!SEPA_CHARS.matcher(name).matches()) {
            errors.add("Der Name des Empfängers enthält nicht erlaubte Zeichen.");
        }
        return name;
    }

    static String iban(String input, List<String> errors) {
        String iban = Ibans.normalize(input);
        if (!Ibans.isValid(iban)) {
            errors.add("Die IBAN ist ungültig (Länge oder Prüfziffer stimmt nicht).");
        }
        return iban;
    }

    /** @return BIC in Großbuchstaben oder {@code null}, wenn keine eingegeben wurde */
    static String bic(String input, List<String> errors) {
        String bic = trim(input).toUpperCase(Locale.ROOT).replace(" ", "");
        if (!bic.isEmpty() && !BIC.matcher(bic).matches()) {
            errors.add("Die BIC ist ungültig (8 oder 11 Zeichen).");
        }
        return bic.isEmpty() ? null : bic;
    }

    /** @return Betrag oder {@code null}, wenn er nicht lesbar ist */
    static BigDecimal amount(String input, List<String> errors) {
        try {
            BigDecimal amount = Amounts.parse(input);
            if (amount.signum() <= 0) {
                errors.add("Der Betrag muss größer als 0 sein.");
            } else if (amount.compareTo(MAX_AMOUNT) > 0) {
                errors.add("Der Betrag ist zu hoch.");
            }
            return amount;
        } catch (IllegalArgumentException e) {
            errors.add(trim(input).isEmpty() ? "Bitte einen Betrag eingeben." : e.getMessage());
            return null;
        }
    }

    static String purpose(String input, List<String> errors) {
        String purpose = trim(input);
        if (purpose.length() > MAX_PURPOSE) {
            errors.add("Der Verwendungszweck darf höchstens " + MAX_PURPOSE + " Zeichen haben.");
        } else if (!SEPA_CHARS.matcher(purpose).matches()) {
            errors.add("Der Verwendungszweck enthält nicht erlaubte Zeichen.");
        }
        return purpose;
    }

    static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
