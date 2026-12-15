package de.bankdesk.bank.fints;

import de.bankdesk.bank.SyncResult.DepotTransactionData;
import de.bankdesk.bank.SyncResult.PositionData;
import org.junit.jupiter.api.Test;
import org.kapott.hbci.GV_Result.GVRWPDepotList;
import org.kapott.hbci.GV_Result.GVRWPDepotUms;
import org.kapott.hbci.structures.BigDecimalValue;
import org.kapott.hbci.structures.TypedValue;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Erfundene Depotdaten, keine echten Konten. */
class DepotMapperTest {

    private static GVRWPDepotList.Entry.Gattung gattung(String isin, String wkn, String name, String saldo,
                                                         int saldoType, String price, int priceType,
                                                         String value) {
        GVRWPDepotList.Entry.Gattung g = new GVRWPDepotList.Entry.Gattung();
        g.isin = isin;
        g.wkn = wkn;
        g.name = name;
        g.saldo = new BigDecimalValue(new BigDecimal(saldo), "EUR");
        g.saldo_type = saldoType;
        g.price = new BigDecimalValue(new BigDecimal(price), priceType == GVRWPDepotList.Entry.Gattung.PRICE_TYPE_PRCT
                ? "" : "USD");
        g.pricetype = priceType;
        g.depotwert = new BigDecimalValue(new BigDecimal(value), "EUR");
        return g;
    }

    @Test
    void bestandMitStueckNominalProzentkursUndFremdwaehrung() {
        GVRWPDepotList.Entry entry = new GVRWPDepotList.Entry();
        entry.timestamp = java.sql.Date.valueOf(LocalDate.of(2026, 12, 15));
        entry.total = new BigDecimalValue(new BigDecimal("7123.45"), "EUR");
        entry.addEntry(gattung("XX0000000001", "A0B1C2", " Aktie A ", "10", GVRWPDepotList.Entry.SALDO_TYPE_STCK,
                "212.34", GVRWPDepotList.Entry.Gattung.PRICE_TYPE_VALUE, "2123.45"));
        entry.addEntry(gattung("XX0000000002", null, "Anleihe B", "5000", GVRWPDepotList.Entry.SALDO_TYPE_WERT,
                "100.00", GVRWPDepotList.Entry.Gattung.PRICE_TYPE_PRCT, "5000.00"));
        entry.addEntry(gattung(null, " ", "ohne Kennung", "1", GVRWPDepotList.Entry.SALDO_TYPE_STCK, "1",
                GVRWPDepotList.Entry.Gattung.PRICE_TYPE_VALUE, "1"));
        GVRWPDepotList result = new GVRWPDepotList();
        result.addEntry(entry);

        DepotMapper.Holdings holdings = DepotMapper.holdings(result);

        assertThat(holdings.snapshotDate()).isEqualTo(LocalDate.of(2026, 12, 15));
        assertThat(holdings.total()).isEqualByComparingTo("7123.45");
        assertThat(holdings.currency()).isEqualTo("EUR");
        assertThat(holdings.skipped()).isEqualTo(1);
        assertThat(holdings.positions()).hasSize(2);
        PositionData share = holdings.positions().get(0);
        assertThat(share.name()).isEqualTo("Aktie A");
        assertThat(share.quantityNominal()).isFalse();
        assertThat(share.pricePercent()).isFalse();
        assertThat(share.priceCurrency()).isEqualTo("USD");
        assertThat(share.marketValue()).isEqualByComparingTo("2123.45");
        PositionData bond = holdings.positions().get(1);
        assertThat(bond.quantityNominal()).isTrue();
        assertThat(bond.pricePercent()).isTrue();
        assertThat(bond.wkn()).isNull();
    }

    @Test
    void ohneGesamtwertSummeDerKurswerte() {
        GVRWPDepotList.Entry entry = new GVRWPDepotList.Entry();
        entry.addEntry(gattung("XX0000000001", null, "A", "1", GVRWPDepotList.Entry.SALDO_TYPE_STCK, "10",
                GVRWPDepotList.Entry.Gattung.PRICE_TYPE_VALUE, "10.50"));
        entry.addEntry(gattung("XX0000000002", null, "B", "1", GVRWPDepotList.Entry.SALDO_TYPE_STCK, "20",
                GVRWPDepotList.Entry.Gattung.PRICE_TYPE_VALUE, "20.25"));
        GVRWPDepotList result = new GVRWPDepotList();
        result.addEntry(entry);

        DepotMapper.Holdings holdings = DepotMapper.holdings(result);

        assertThat(holdings.snapshotDate()).isNull();
        assertThat(holdings.total()).isEqualByComparingTo("30.75");
        assertThat(DepotMapper.holdings(new GVRWPDepotList()).positions()).isEmpty();
    }

    @Test
    void umsaetzeMitRichtungUndStorno() {
        GVRWPDepotUms.Entry.FinancialInstrument instrument = new GVRWPDepotUms.Entry.FinancialInstrument();
        instrument.isin = "XX0000000001";
        instrument.name = "Fonds C";
        instrument.transactions.add(transaction(GVRWPDepotUms.Entry.FinancialInstrument.Transaction.RICHTUNG_ERHALT,
                "3", false));
        instrument.transactions.add(transaction(
                GVRWPDepotUms.Entry.FinancialInstrument.Transaction.RICHTUNG_LIEFERUNG, "2", true));
        GVRWPDepotUms.Entry entry = new GVRWPDepotUms.Entry();
        entry.instruments.add(instrument);
        GVRWPDepotUms result = new GVRWPDepotUms();
        result.addEntry(entry);

        List<DepotTransactionData> list = DepotMapper.transactions(result);

        assertThat(list).hasSize(2);
        assertThat(list.get(0).quantity()).isEqualByComparingTo("3");
        assertThat(list.get(0).tradeDate()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(list.get(0).valueDate()).isEqualTo(LocalDate.of(2026, 12, 3));
        assertThat(list.get(0).isin()).isEqualTo("XX0000000001");
        assertThat(list.get(0).amount()).isEqualByComparingTo("-300.00");
        assertThat(list.get(0).reference()).isEqualTo("REF1");
        assertThat(list.get(0).cancelled()).isFalse();
        assertThat(list.get(1).quantity()).isEqualByComparingTo("-2");
        assertThat(list.get(1).cancelled()).isTrue();
    }

    private static GVRWPDepotUms.Entry.FinancialInstrument.Transaction transaction(int richtung, String anzahl,
                                                                                  boolean storno) {
        GVRWPDepotUms.Entry.FinancialInstrument.Transaction t =
                new GVRWPDepotUms.Entry.FinancialInstrument.Transaction();
        t.richtung = richtung;
        t.anzahl = new TypedValue(new BigDecimal(anzahl), "", TypedValue.TYPE_STCK);
        t.betrag = new BigDecimalValue(new BigDecimal("-300.00"), "EUR");
        t.datum = java.sql.Date.valueOf(LocalDate.of(2026, 12, 1));
        t.datum_valuta = java.sql.Date.valueOf(LocalDate.of(2026, 12, 3));
        t.kundenreferenz = "REF1";
        t.storno = storno;
        return t;
    }
}
