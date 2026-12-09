package de.bankdesk.domain;

/** Vergleich einer Sachkonten-Regel; immer ohne Unterscheidung von Groß- und Kleinschreibung. */
public enum RuleOperator {
    CONTAINS("enthält"),
    STARTS_WITH("beginnt mit"),
    EQUALS("ist gleich"),
    REGEX("passt zu (regulärer Ausdruck)");

    private final String label;

    RuleOperator(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
