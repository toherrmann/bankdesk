package de.bankdesk.domain;

/** Feld eines Umsatzes, das eine Sachkonten-Regel prüft. */
public enum RuleField {
    COUNTERPARTY("Gegenpartei"),
    COUNTERPARTY_IBAN("IBAN der Gegenpartei"),
    PURPOSE("Verwendungszweck"),
    ANY_TEXT("Gegenpartei oder Zweck");

    private final String label;

    RuleField(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
