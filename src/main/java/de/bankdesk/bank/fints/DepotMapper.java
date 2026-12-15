package de.bankdesk.bank.fints;

import de.bankdesk.bank.SyncResult.DepotTransactionData;
import de.bankdesk.bank.SyncResult.PositionData;
import org.kapott.hbci.GV_Result.GVRWPDepotList;
import org.kapott.hbci.GV_Result.GVRWPDepotUms;
import org.kapott.hbci.structures.BigDecimalValue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.LocalDateTime;
import java.time.ZoneId;
import java.util.ArrayList;
import java.util.Date;
import java.util.List;

/**
 * Bildet die Depot-Ergebnisse von hbci4j ({@code WPDepotList}: MT535, {@code WPDepotUms}: MT536) auf die Records der
 * Bankschicht ab.
 *
 * <p>GEPRÜFT (flatex, 15.12.2026, Aufbau per Diagnose {@code SegmentProbe}): Je Position schickt flatex nur
 * {@code 35B} (ISIN, Name), {@code 90B::MRKT} (Kurs), {@code 93B::AGGR} (Bestand), {@code 19A::HOLD} (Kurswert) und
 * {@code 70E::HOLD} (Zusatzangaben), kein Kursdatum ({@code 98A/C::PRIC}); {@code priceTime} bleibt dort leer.
 * Umsätze kommen mit {@code 98A::ESET}/{@code SETT}. Mit dem Online-Banking verglichen und stimmig: Stückzahl, Kurs
 * und Kurswert der 5 Positionen, Datum, Stück mit Vorzeichen und Betrag der 4 Umsätze.
 * UNGEPRÜFT: Anleihen (Nominal, Kurs in Prozent), Einstandspreis und Stornos – flatex lieferte keine, das Depot der
 * Deutschen Bank ist leer.
 */
final class DepotMapper {

    /** Bestand eines Depots laut Bank. */
    record Holdings(LocalDate snapshotDate, BigDecimal total, String currency, List<PositionData> positions,
                    int skipped) {
    }

    private DepotMapper() {
    }

    /**
     * Bestand aus allen Einträgen des Ergebnisses (je Depot einer; angefragt wird ein Depot). Gattungen ohne ISIN
     * und WKN zählen als übersprungen. Fehlt der Gesamtwert, ist er die Summe der Kurswerte (nur bei einer Währung).
     */
    static Holdings holdings(GVRWPDepotList result) {
        LocalDate snapshot = null;
        BigDecimal total = null;
        String currency = null;
        List<PositionData> positions = new ArrayList<>();
        int skipped = 0;
        GVRWPDepotList.Entry[] entries = result == null ? null : result.getEntries();
        for (GVRWPDepotList.Entry entry : entries == null ? new GVRWPDepotList.Entry[0] : entries) {
            if (snapshot == null) {
                snapshot = date(entry.timestamp);
            }
            if (entry.total != null && entry.total.getValue() != null) {
                total = total == null ? entry.total.getValue() : total.add(entry.total.getValue());
                currency = entry.total.getCurr();
            }
            GVRWPDepotList.Entry.Gattung[] gattungen = entry.getEntries();
            for (GVRWPDepotList.Entry.Gattung g : gattungen == null ? new GVRWPDepotList.Entry.Gattung[0]
                    : gattungen) {
                if (blank(g.isin) && blank(g.wkn)) {
                    skipped++;
                    continue;
                }
                positions.add(new PositionData(text(g.isin), text(g.wkn), text(g.name), value(g.saldo),
                        g.saldo_type == GVRWPDepotList.Entry.SALDO_TYPE_WERT, value(g.price),
                        g.pricetype == GVRWPDepotList.Entry.Gattung.PRICE_TYPE_PRCT, curr(g.price),
                        dateTime(g.timestamp_price), value(g.depotwert), curr(g.depotwert), value(g.einstandspreis)));
            }
        }
        if (total == null && !positions.isEmpty()) {
            List<String> currencies = positions.stream().map(PositionData::valueCurrency).distinct().toList();
            if (currencies.size() == 1 && positions.stream().allMatch(p -> p.marketValue() != null)) {
                total = positions.stream().map(PositionData::marketValue).reduce(BigDecimal.ZERO, BigDecimal::add);
                currency = currencies.getFirst();
            }
        }
        return new Holdings(snapshot, total, currency, positions, skipped);
    }

    /**
     * Wertpapierumsätze. Die Stückzahl liefert MT536 ohne Vorzeichen; Lieferungen (Abgänge) werden negativ.
     * Umsätze ohne Datum bleiben drin und werden beim Speichern gemeldet.
     */
    static List<DepotTransactionData> transactions(GVRWPDepotUms result) {
        List<DepotTransactionData> list = new ArrayList<>();
        GVRWPDepotUms.Entry[] entries = result == null ? null : result.getEntries();
        for (GVRWPDepotUms.Entry entry : entries == null ? new GVRWPDepotUms.Entry[0] : entries) {
            for (GVRWPDepotUms.Entry.FinancialInstrument instrument : entry.instruments) {
                for (GVRWPDepotUms.Entry.FinancialInstrument.Transaction t : instrument.transactions) {
                    BigDecimal quantity = value(t.anzahl);
                    if (quantity != null
                            && t.richtung == GVRWPDepotUms.Entry.FinancialInstrument.Transaction.RICHTUNG_LIEFERUNG) {
                        quantity = quantity.abs().negate();
                    }
                    list.add(new DepotTransactionData(date(t.datum), date(t.datum_valuta), text(instrument.isin),
                            text(instrument.wkn), text(instrument.name), quantity, value(t.betrag), curr(t.betrag),
                            text(t.gegenpartei), text(t.freitext_details), text(t.kundenreferenz), t.storno));
                }
            }
        }
        return list;
    }

    private static BigDecimal value(BigDecimalValue value) {
        return value == null ? null : value.getValue();
    }

    private static String curr(BigDecimalValue value) {
        return value == null ? null : text(value.getCurr());
    }

    static LocalDate date(Date date) {
        if (date == null) {
            return null;
        }
        if (date instanceof java.sql.Date sql) {
            return sql.toLocalDate();
        }
        return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDate();
    }

    private static LocalDateTime dateTime(Date date) {
        if (date == null) {
            return null;
        }
        if (date instanceof java.sql.Date sql) {
            return sql.toLocalDate().atStartOfDay();
        }
        return date.toInstant().atZone(ZoneId.systemDefault()).toLocalDateTime();
    }

    private static boolean blank(String value) {
        return value == null || value.isBlank();
    }

    private static String text(String value) {
        return blank(value) ? null : value.strip();
    }
}
