package de.bankdesk.service.filter;

import org.springframework.core.annotation.Order;
import org.springframework.stereotype.Component;

import java.util.List;

/**
 * Import-Filter „Verwendungszweck aufbereiten“: setzt den Verwendungszweck aus den MT940-Zeilen ohne zerrissene
 * Wörter zusammen (falls vorhanden), entfernt die SEPA-Kürzel ({@code SVWZ+}, {@code EREF+} …) und legt die übrigen
 * Angaben in eigenen Feldern ab (siehe {@link SepaPurpose}). Das Original bleibt für den Fingerprint unverändert.
 * Läuft vor den Sachkonten-Regeln, damit diese auch den aufbereiteten Text prüfen; deterministisch, daher bei
 * jedem Anlass erneut. Von Hand bearbeitete Verwendungszwecke ({@link FilterableBooking#purposeEdited()}) bleiben.
 */
@Component
@Order(10)
public class PurposeCleanupFilter implements ImportFilter {

    @Override
    public String id() {
        return "purpose-cleanup";
    }

    @Override
    public String name() {
        return "Verwendungszweck aufbereiten";
    }

    @Override
    public int apply(List<FilterableBooking> bookings, ImportFilterContext context) {
        int changed = 0;
        for (FilterableBooking booking : bookings) {
            if (booking.purposeEdited()) {
                continue; // von Hand bearbeitet (Detaildialog): nicht überschreiben
            }
            List<String> lines = booking.purposeLines();
            String source = lines == null ? booking.purpose() : SepaPurpose.joinLines(lines);
            SepaPurpose details = SepaPurpose.parse(source);
            if (!details.equals(booking.purposeDetails())) {
                booking.setPurposeDetails(details);
                changed++;
            }
        }
        return changed;
    }
}
