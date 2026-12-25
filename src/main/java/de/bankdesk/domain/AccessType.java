package de.bankdesk.domain;

/** Art eines Bank-Zugangs. */
public enum AccessType {

    /** FinTS/HBCI mit PIN und TAN über hbci4j. */
    FINTS,

    /** PSD2 über Enable Banking: Freigabe im Browser, gilt einige Monate; nur Abruf, keine Aufträge. */
    PSD2,

    /**
     * Amazon-Bestellungen (amazon.de): Der Benutzer meldet sich im eingebetteten Browser selbst an, BankDesk liest
     * die Seiten „Ihre Zahlungen“ und „Meine Bestellungen“; nur Abruf.
     */
    AMAZON
}
