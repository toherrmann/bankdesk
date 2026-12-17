package de.bankdesk.service;

import java.util.List;
import java.util.Locale;

/**
 * Felder eines Umsatzes beim CSV-Import mit ihren Spaltennamen. Der erste Name gehört zum
 * BankDesk-Standardformat; die weiteren sind übliche Namen aus den Exporten der Banken und belegen die
 * Spaltenzuordnung vor (frühere Namen haben Vorrang, wenn mehrere Spalten passen).
 */
public enum BookingCsvField {

    BOOKING_DATE("Buchungstag", true, "Buchungstag", "Buchungsdatum", "Datum", "Buchung"),
    VALUE_DATE("Valuta", false, "Valuta", "Wertstellung", "Wertstellungsdatum", "Valutadatum", "Wert"),
    AMOUNT("Betrag", true, "Betrag", "Betrag (€)", "Betrag (EUR)", "Betrag in EUR", "Umsatz", "Umsatz in EUR"),
    DEBIT("Soll", false, "Soll", "Soll (EUR)", "Soll (€)", "Belastung", "Ausgang"),
    CREDIT("Haben", false, "Haben", "Haben (EUR)", "Haben (€)", "Gutschrift", "Eingang"),
    CURRENCY("Währung", false, "Währung", "Waehrung", "Whrg.", "Currency"),
    COUNTERPARTY("Empfänger/Auftraggeber", false, "Empfänger/Auftraggeber", "Auftraggeber/Empfänger",
            "Begünstigter/Auftraggeber", "Zahlungsempfänger*in", "Zahlungspflichtige*r",
            "Name Zahlungsbeteiligter", "Beguenstigter/Zahlungspflichtiger", "Begünstigter/Zahlungspflichtiger",
            "Empfänger", "Auftraggeber", "Gegenpartei", "Name"),
    COUNTERPARTY_IBAN("IBAN", false, "IBAN", "IBAN Gegenkonto", "IBAN Zahlungsbeteiligter", "Kontonummer/IBAN",
            "Gegenkonto", "Kontonummer"),
    PURPOSE("Verwendungszweck", false, "Verwendungszweck", "Vorgang/Verwendungszweck", "Buchungstext",
            "Beschreibung", "Text"),
    CATEGORY("Kategorie", false, "Kategorie"),
    LEDGER_ACCOUNT("Sachkonto", false, "Sachkonto"),
    BALANCE("Saldo", false, "Saldo", "Saldo (€)", "Saldo (EUR)", "Saldo in EUR", "Kontostand", "Kontostand (€)",
            "Kontostand (EUR)", "Saldo nach Buchung"),
    ACCOUNT_IBAN("IBAN des eigenen Kontos", false, "IBAN Kontoinhaber", "IBAN Auftragskonto", "Eigene IBAN",
            "Auftragskonto");

    private final String label;
    private final boolean required;
    private final List<String> headers;

    BookingCsvField(String label, boolean required, String... headers) {
        this.label = label;
        this.required = required;
        this.headers = List.of(headers).stream().map(BookingCsvField::normalizeHeader).toList();
    }

    public String label() {
        return label;
    }

    /** Pflichtfeld (Betrag lässt sich auch durch Soll und Haben ersetzen). */
    public boolean required() {
        return required;
    }

    /** Rang des Spaltennamens (0 = bester) oder -1, wenn er nicht zu diesem Feld passt. */
    int rank(String header) {
        return headers.indexOf(normalizeHeader(header));
    }

    /** Vergleichsform eines Spaltennamens: klein, ohne Leerzeichen und Anführungszeichen. */
    static String normalizeHeader(String header) {
        return header == null ? "" : header.replace("\"", "").replaceAll("\\s", "").toLowerCase(Locale.ROOT);
    }
}
