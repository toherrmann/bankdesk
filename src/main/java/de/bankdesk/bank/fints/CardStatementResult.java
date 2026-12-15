package de.bankdesk.bank.fints;

import org.kapott.hbci.GV_Result.HBCIJobResultImpl;

import java.util.ArrayList;
import java.util.List;
import java.util.Properties;

/**
 * Ergebnis von {@code GVKartenUmsatz}: je Antwortsegment HIKKU (beim Blättern mehrere) dessen Daten, die Schlüssel
 * ohne den Segment-Präfix (z. B. {@code balance.value}, {@code transactions_2.bookingdate}). Ausgewertet von
 * {@link CardStatements}.
 */
public class CardStatementResult extends HBCIJobResultImpl {

    private final List<Properties> segments = new ArrayList<>();

    /** Übernimmt die Daten des Segments unter {@code header} aus der Antwort. */
    public void addSegment(Properties data, String header) {
        Properties segment = new Properties();
        String prefix = header + ".";
        for (String key : data.stringPropertyNames()) {
            if (key.startsWith(prefix)) {
                segment.setProperty(key.substring(prefix.length()), data.getProperty(key));
            }
        }
        segments.add(segment);
    }

    public List<Properties> segments() {
        return List.copyOf(segments);
    }
}
