package de.bankdesk.service;

/**
 * PIN für einen Bankaufruf.
 *
 * @param pin  eingegebene PIN oder {@code null}: die gespeicherte nehmen
 * @param save die PIN nach erfolgreichem Aufruf speichern
 */
@SuppressWarnings("java:S6218") // kein equals/hashCode für char[] (PIN), wird nie verglichen
public record PinEntry(char[] pin, boolean save) {

    /** Die gespeicherte PIN verwenden; ohne gespeicherte PIN folgt eine {@link PinRequiredException}. */
    public static PinEntry stored() {
        return new PinEntry(null, false);
    }

    @Override
    public String toString() {
        return "PinEntry[save=" + save + "]"; // ohne PIN
    }
}
