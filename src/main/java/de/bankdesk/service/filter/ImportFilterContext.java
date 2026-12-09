package de.bankdesk.service.filter;

/** Wofür die Filter laufen: Konto der Umsätze und Anlass. */
public record ImportFilterContext(long accountId, Trigger trigger) {

    /** Anlass eines Filterlaufs. */
    public enum Trigger {
        /** Neue Umsätze aus dem Bankabruf. */
        BANK,
        /** Neue Umsätze aus dem CSV-Import. */
        IMPORT,
        /** Nachträglich auf vorhandene Umsätze angewendet. */
        REAPPLY
    }
}
