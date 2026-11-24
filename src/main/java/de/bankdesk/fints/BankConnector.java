package de.bankdesk.fints;

import de.bankdesk.domain.BookingEntry;

import java.time.LocalDate;
import java.util.List;

/**
 * Abstraktion der Bankanbindung. Die UI und die Datenbank kennen nur dieses
 * Interface, nicht hbci4j. So laesst sich die Anbindung spaeter austauschen
 * (z. B. gegen eine PSD2-API).
 */
public interface BankConnector {

    /**
     * Baut eine Verbindung zur Bank auf und liefert die Anzahl der dort gefundenen Konten.
     * Blockiert (Netzwerk, ggf. TAN-Abfrage), darf also nicht im JavaFX-Thread laufen.
     *
     * @throws UserCancelledException wenn der Benutzer eine Abfrage abbricht
     */
    int testConnection(BankLogin login, String fintsUrl);

    /** Holt Umsaetze fuer das Konto seit dem angegebenen Datum. */
    List<BookingEntry> fetchBookings(BankLogin login, String iban, LocalDate since);

    /**
     * Zugangsdaten werden nur im Speicher gehalten und nie persistiert oder geloggt.
     * Die PIN wird als char[] uebergeben, damit sie nach Gebrauch ueberschrieben werden kann.
     */
    @SuppressWarnings("java:S6218") // kein Equals/HashCode fuer char[] (PIN) implementieren, da PIN nicht persistiert wird
    record BankLogin(String bankCode, String userId, char[] pin) {
    }
}
