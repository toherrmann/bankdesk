package de.bankdesk.bank;

import java.time.LocalDate;
import java.util.Map;

/**
 * Was bei einem Abruf geholt werden soll. Konten werden immer geliefert.
 *
 * @param balances      Salden abrufen
 * @param bookings      Umsätze abrufen
 * @param bookingsSince Startdatum der Umsätze je Konto (Schlüssel: IBAN, bei Konten ohne IBAN die Kontonummer,
 *                      siehe {@link SyncResult.AccountData#key()}; z. B. letzter bekannter Buchungstag)
 * @param defaultSince  Startdatum für Konten ohne Eintrag in {@code bookingsSince};
 *                      {@code null} = alle Umsätze, die die Bank liefert
 */
public record SyncRequest(boolean balances, boolean bookings, Map<String, LocalDate> bookingsSince,
                          LocalDate defaultSince) {

    public SyncRequest {
        bookingsSince = Map.copyOf(bookingsSince);
    }

    public static SyncRequest accountsAndBalances() {
        return new SyncRequest(true, false, Map.of(), null);
    }

    public static SyncRequest withBookings(Map<String, LocalDate> since, LocalDate defaultSince) {
        return new SyncRequest(true, true, since, defaultSince);
    }

    /** Konten in {@code since} ab dem angegebenen Tag, alle übrigen mit allen verfügbaren Umsätzen. */
    public static SyncRequest withBookings(Map<String, LocalDate> since) {
        return new SyncRequest(true, true, since, null);
    }

    /**
     * Startdatum der Umsätze für das Konto (IBAN, sonst Kontonummer); {@code null} heißt: alle, die die Bank liefert.
     */
    public LocalDate sinceFor(String key) {
        return bookingsSince.getOrDefault(key, defaultSince);
    }
}
