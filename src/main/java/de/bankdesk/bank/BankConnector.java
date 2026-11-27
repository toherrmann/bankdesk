package de.bankdesk.bank;

/**
 * Abstraktion der Bankanbindung. Services kennen nur dieses Interface, nicht hbci4j. So lässt
 * sich die Anbindung austauschen (Mock-Bank, später z. B. PSD2).
 *
 * <p>Alle Methoden blockieren (Netzwerk, ggf. PIN/TAN-Abfrage über {@link BankInteraction}) und
 * dürfen nicht im JavaFX-Thread laufen. Jeder Aufruf ist eine Sitzung mit der Bank: alle
 * Geschäftsvorfälle einer Benutzeraktion werden gebündelt, damit möglichst nur eine TAN nötig ist.
 * Die Rückgaben sind reine Datenobjekte, keine JPA-Entitäten.
 *
 * @throws UserCancelledException wenn der Benutzer eine Abfrage abbricht
 */
public interface BankConnector {

    /** Ruft Konten und je nach {@code request} Salden und Umsätze ab. */
    SyncResult synchronize(BankLogin login, BankEndpoint endpoint, SyncRequest request);

    /** Führt eine (Termin-)Überweisung aus, inklusive Empfängerprüfung und TAN. */
    TransferResult transfer(BankLogin login, BankEndpoint endpoint, TransferOrder order);

    /** Entfernt lokal gespeicherte Bankdaten eines Zugangs (z. B. die hbci4j-Passport-Datei). */
    void deleteLocalData(String bankCode, String userId);
}
