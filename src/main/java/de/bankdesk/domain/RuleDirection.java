package de.bankdesk.domain;

import java.math.BigDecimal;

/** Für welche Umsätze eine Sachkonten-Regel gilt: alle, nur Eingänge (Betrag &gt; 0) oder nur Ausgänge (&lt; 0). */
public enum RuleDirection {
    ANY("Ein- und Ausgänge"),
    INCOMING("nur Eingänge"),
    OUTGOING("nur Ausgänge");

    private final String label;

    RuleDirection(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }

    /** Passt der Betrag zur Richtung? Ein fehlender Betrag passt nur zu {@link #ANY}. */
    public boolean matches(BigDecimal amount) {
        return switch (this) {
            case ANY -> true;
            case INCOMING -> amount != null && amount.signum() > 0;
            case OUTGOING -> amount != null && amount.signum() < 0;
        };
    }
}
