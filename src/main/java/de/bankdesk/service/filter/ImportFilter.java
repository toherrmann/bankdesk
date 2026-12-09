package de.bankdesk.service.filter;

import java.util.List;

/**
 * Ein Import-Filter bereitet neue Umsätze auf, bevor sie gespeichert werden (Bankabruf, CSV-Import), und lässt
 * sich nachträglich auf vorhandene Umsätze anwenden. Filter sind Spring-Beans: eine neue Implementierung mit
 * {@code @Component} wird automatisch Teil der {@link ImportFilterChain}; die Reihenfolge bestimmt
 * {@code @Order} (kleinere Werte zuerst).
 *
 * <p>Ein Filter darf nur die Felder ändern, die {@link FilterableBooking} zum Schreiben anbietet; die Felder des
 * Fingerprints bleiben unverändert, damit die Duplikaterkennung stabil bleibt. Er läuft in der Transaktion des
 * Aufrufers und darf die Bank nicht aufrufen.
 */
public interface ImportFilter {

    /** Stabiler Schlüssel, z. B. für Logs und spätere Einstellungen. */
    String id();

    /** Bezeichnung für die Oberfläche. */
    String name();

    /**
     * Bearbeitet die Umsätze eines Kontos.
     *
     * @return Anzahl der Umsätze, die der Filter geändert hat (für die Rückmeldung an den Benutzer)
     */
    int apply(List<FilterableBooking> bookings, ImportFilterContext context);
}
