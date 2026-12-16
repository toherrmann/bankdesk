package de.bankdesk.service.datev;

import java.math.BigDecimal;
import java.util.List;

/**
 * Was der Export schreiben würde, und warum er nicht geht.
 *
 * @param count     Anzahl der Umsätze (ohne Betrag 0)
 * @param incoming  Summe der Eingänge
 * @param outgoing  Summe der Ausgänge (negativ)
 * @param errors    Gründe, die den Export sperren; leer = Export möglich
 */
public record DatevExportPreview(int count, BigDecimal incoming, BigDecimal outgoing, List<String> errors) {

    public DatevExportPreview {
        errors = List.copyOf(errors);
    }

    public boolean exportable() {
        return errors.isEmpty();
    }
}
