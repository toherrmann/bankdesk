package de.bankdesk.bank.fints;

import de.bankdesk.bank.StatementData;
import org.kapott.hbci.GV_Result.GVRKontoauszug.GVRKontoauszugEntry;

import java.nio.charset.StandardCharsets;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneId;

/**
 * Bildet die Kontoauszüge von hbci4j ({@code KontoauszugPdf}, {@code Kontoauszug}) auf {@link StatementData} ab.
 * Statisch und ohne Sitzung, damit es sich mit erfundenen Werten testen lässt.
 */
final class StatementMapper {

    private static final byte[] PDF_MAGIC = "%PDF-".getBytes(StandardCharsets.US_ASCII);

    private StatementMapper() {
    }

    /**
     * Auszug als PDF, oder {@code null}, wenn der Eintrag keine PDF-Daten enthält (anderes Format oder leer).
     * hbci4j dekodiert Base64 bei HKEKP selbst; bei HKEKA liefert es die Bytes, wie sie kamen.
     */
    static StatementData statement(GVRKontoauszugEntry entry) {
        byte[] data = entry.getData();
        if (!isPdf(data)) {
            return null;
        }
        byte[] receipt = entry.getReceipt();
        return new StatementData(
                entry.getYear() > 0 ? entry.getYear() : null,
                entry.getNumber() > 0 ? entry.getNumber() : null,
                toLocalDate(entry.getStartDate()),
                toLocalDate(entry.getEndDate()),
                toLocalDate(entry.getDate()),
                blankToNull(entry.getFilename()),
                data,
                receipt == null || receipt.length == 0 ? null : receipt);
    }

    /** Beginnt mit {@code %PDF-}? */
    static boolean isPdf(byte[] data) {
        if (data == null || data.length < PDF_MAGIC.length) {
            return false;
        }
        for (int i = 0; i < PDF_MAGIC.length; i++) {
            if (data[i] != PDF_MAGIC[i]) {
                return false;
            }
        }
        return true;
    }

    /** Kurze Beschreibung für Hinweise und Logs, ohne Inhalt. */
    static String describe(GVRKontoauszugEntry entry) {
        if (entry.getYear() > 0 && entry.getNumber() > 0) {
            return "Auszug " + entry.getNumber() + "/" + entry.getYear();
        }
        return "Auszug ohne Nummer";
    }

    private static LocalDate toLocalDate(java.util.Date date) {
        // über getTime: java.sql.Date kennt toInstant nicht
        return date == null ? null : Instant.ofEpochMilli(date.getTime()).atZone(ZoneId.systemDefault()).toLocalDate();
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
