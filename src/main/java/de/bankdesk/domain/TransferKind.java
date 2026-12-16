package de.bankdesk.domain;

/** Art eines Auftrags im Überweisungsprotokoll ({@link Transfer}). */
public enum TransferKind {
    /** Überweisung, Termin- oder Echtzeitüberweisung. */
    UEBERWEISUNG,
    DAUERAUFTRAG_NEU,
    DAUERAUFTRAG_AENDERN,
    DAUERAUFTRAG_LOESCHEN,
    TERMINUEBERWEISUNG_LOESCHEN
}
