package de.bankdesk.bank;

import java.util.List;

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

    /**
     * Ruft den Bestand an Daueraufträgen und Terminüberweisungen eines Kontos ab (nur, was die UPD erlauben).
     * Bei manchen Banken (DKB) mit TAN.
     */
    OrdersResult fetchOrders(BankLogin login, BankEndpoint endpoint, String iban);

    /** Legt einen Dauerauftrag an ({@code data.orderId() == null}) oder ändert ihn; mit Empfängerprüfung und TAN. */
    OrderResult submitStandingOrder(BankLogin login, BankEndpoint endpoint, StandingOrderOrder order);

    /** Löscht einen Dauerauftrag; die Bank verlangt dafür alle Daten des Auftrags. */
    OrderResult deleteStandingOrder(BankLogin login, BankEndpoint endpoint, StandingOrderOrder order);

    /** Löscht eine vorgemerkte Terminüberweisung; die Bank verlangt dafür alle Daten des Auftrags. */
    OrderResult deleteScheduledTransfer(BankLogin login, BankEndpoint endpoint, String sourceIban,
                                        String sourceOwnerName, ScheduledTransferData transfer);

    /**
     * Holt neue elektronische Kontoauszüge (PDF) eines Kontos. Offene Empfangsquittungen früherer Abrufe gehen in
     * derselben Sitzung vorher an die Bank, damit es bei einer TAN pro Sitzung bleibt.
     *
     * @param pendingReceipts Quittungen früherer Auszüge, die die Bank noch nicht bekommen hat
     */
    StatementsResult fetchStatements(BankLogin login, BankEndpoint endpoint, String iban,
                                     List<byte[]> pendingReceipts);

    /** Entfernt lokal gespeicherte Bankdaten eines Zugangs (z. B. die hbci4j-Passport-Datei). */
    void deleteLocalData(String bankCode, String userId);
}
