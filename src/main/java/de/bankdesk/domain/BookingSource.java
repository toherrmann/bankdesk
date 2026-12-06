package de.bankdesk.domain;

/** Herkunft eines Umsatzes. Ein Buchungstag eines Kontos stammt immer aus genau einer Quelle. */
public enum BookingSource {

    /** Abruf bei der Bank (FinTS bzw. Mock-Bank). */
    BANK("Bankabruf"),
    /** Import aus einer CSV-Datei. */
    IMPORT("CSV-Import");

    private final String label;

    BookingSource(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
