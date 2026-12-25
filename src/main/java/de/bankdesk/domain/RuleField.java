package de.bankdesk.domain;

/** Feld eines Umsatzes, das eine Sachkonten-Regel prüft. */
public enum RuleField {
    COUNTERPARTY("Empfänger/Auftraggeber"),
    COUNTERPARTY_IBAN("IBAN Empfänger/Auftraggeber"),
    PURPOSE("Verwendungszweck"),
    /** E-Mail-Adresse der Gegenpartei; liefern nur manche PSD2-Banken (PayPal). */
    COUNTERPARTY_EMAIL("E-Mail Empfänger/Auftraggeber"),
    /** Nicht mehr für neue Regeln angeboten; vorhandene Regeln damit gelten weiter. */
    ANY_TEXT("Empfänger/Auftraggeber oder Zweck");

    /** Felder, die der Regel-Dialog für neue Regeln anbietet (ohne {@link #ANY_TEXT}). */
    public static RuleField[] selectable() {
        return new RuleField[] {COUNTERPARTY, COUNTERPARTY_IBAN, COUNTERPARTY_EMAIL, PURPOSE};
    }

    private final String label;

    RuleField(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
