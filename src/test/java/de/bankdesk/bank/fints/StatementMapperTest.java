package de.bankdesk.bank.fints;

import de.bankdesk.bank.StatementData;
import org.junit.jupiter.api.Test;
import org.kapott.hbci.GV_Result.GVRKontoauszug.GVRKontoauszugEntry;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;

import static org.assertj.core.api.Assertions.assertThat;

/** Abbildung der hbci4j-Kontoauszüge, mit erfundenen Werten. */
class StatementMapperTest {

    private static final byte[] PDF = "%PDF-1.4\nTest\n%%EOF".getBytes(StandardCharsets.ISO_8859_1);

    private static Date date(int year, int month, int day) {
        return Date.from(LocalDate.of(year, month, day).atStartOfDay(ZoneId.systemDefault()).toInstant());
    }

    @Test
    void uebernimmtAlleAngaben() {
        GVRKontoauszugEntry entry = new GVRKontoauszugEntry();
        entry.setData(PDF);
        entry.setYear(2026);
        entry.setNumber(11);
        entry.setStartDate(date(2026, 11, 1));
        entry.setEndDate(date(2026, 11, 30));
        entry.setDate(date(2026, 12, 1));
        entry.setFilename(" Auszug_11.pdf ");
        entry.setReceipt("QUITTUNG".getBytes(StandardCharsets.ISO_8859_1));

        StatementData statement = StatementMapper.statement(entry);

        assertThat(statement.year()).isEqualTo(2026);
        assertThat(statement.number()).isEqualTo(11);
        assertThat(statement.startDate()).isEqualTo(LocalDate.of(2026, 11, 1));
        assertThat(statement.endDate()).isEqualTo(LocalDate.of(2026, 11, 30));
        assertThat(statement.createdDate()).isEqualTo(LocalDate.of(2026, 12, 1));
        assertThat(statement.fileName()).isEqualTo("Auszug_11.pdf");
        assertThat(statement.pdf()).isEqualTo(PDF);
        assertThat(statement.receipt()).isEqualTo("QUITTUNG".getBytes(StandardCharsets.ISO_8859_1));
        assertThat(StatementMapper.describe(entry)).isEqualTo("Auszug 11/2026");
    }

    @Test
    void ohneNummerZeitraumUndQuittung() {
        GVRKontoauszugEntry entry = new GVRKontoauszugEntry();
        entry.setData(PDF);
        entry.setReceipt(new byte[0]);

        StatementData statement = StatementMapper.statement(entry);

        assertThat(statement.year()).isNull();
        assertThat(statement.number()).isNull();
        assertThat(statement.startDate()).isNull();
        assertThat(statement.fileName()).isNull();
        assertThat(statement.receipt()).isNull();
        assertThat(StatementMapper.describe(entry)).isEqualTo("Auszug ohne Nummer");
    }

    @Test
    void ohnePdfDatenKeinAuszug() {
        GVRKontoauszugEntry empty = new GVRKontoauszugEntry();
        GVRKontoauszugEntry mt940 = new GVRKontoauszugEntry();
        mt940.setData(":20:STARTUMS".getBytes(StandardCharsets.ISO_8859_1));

        assertThat(StatementMapper.statement(empty)).isNull();
        assertThat(StatementMapper.statement(mt940)).isNull();
    }
}
