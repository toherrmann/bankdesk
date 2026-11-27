package de.bankdesk.domain;

/** Stand eines Überweisungsauftrags im Protokoll. */
public enum TransferStatus {
    /** Angelegt, noch nicht an die Bank gesendet (oder Sendung läuft). */
    ENTWURF,
    /** Von der Bank angenommen. */
    GESENDET,
    /** Von der Bank abgelehnt oder technischer Fehler. */
    FEHLGESCHLAGEN,
    /** Vom Benutzer abgebrochen (PIN, Empfängerprüfung oder TAN). */
    ABGEBROCHEN
}
