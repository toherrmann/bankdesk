package de.bankdesk.bank.fints;

import de.bankdesk.bank.Schedule;
import de.bankdesk.bank.ScheduledTransferData;
import de.bankdesk.bank.StandingOrderData;
import org.junit.jupiter.api.Test;
import org.kapott.hbci.GV_Result.GVRDauerList;
import org.kapott.hbci.GV_Result.GVRTermUebList;
import org.kapott.hbci.structures.Konto;
import org.kapott.hbci.structures.Value;

import java.math.BigDecimal;
import java.time.LocalDate;
import java.time.ZoneId;
import java.util.Date;
import java.util.Properties;

import static org.assertj.core.api.Assertions.assertThat;

/** Erfundene Werte im Aufbau der hbci4j-Ergebnisse ({@code GVRDauerList}, {@code GVRTermUebList}). */
class StandingOrderMapperTest {

    private static Date date(int year, int month, int day) {
        return Date.from(LocalDate.of(year, month, day).atStartOfDay(ZoneId.systemDefault()).toInstant());
    }

    private static Konto other(String name, String iban) {
        Konto konto = new Konto();
        konto.name = name;
        konto.iban = iban;
        return konto;
    }

    @Test
    void dauerauftragMonatlichZumMonatsletztenOhneEnde() {
        GVRDauerList.Dauer entry = new GVRDauerList.Dauer();
        entry.orderid = " 4711 ";
        entry.other = other("Erika Mustermann", "DE02 5001 0517 0137 0750 30");
        entry.value = new Value(new BigDecimal("100.00"), "EUR");
        entry.addUsage("Sparplan");
        entry.addUsage(" Monat ");
        entry.firstdate = date(2025, 1, 31);
        entry.timeunit = "M";
        entry.turnus = 1;
        entry.execday = 99;
        entry.nextdate = new java.sql.Date(date(2026, 12, 31).getTime());
        entry.can_change = true;
        entry.can_delete = false;

        StandingOrderData data = StandingOrderMapper.standingOrder(entry);

        assertThat(data.orderId()).isEqualTo("4711");
        assertThat(data.recipientIban()).isEqualTo("DE02500105170137075030");
        assertThat(data.amount()).isEqualByComparingTo("100.00");
        assertThat(data.purpose()).isEqualTo("Sparplan Monat");
        assertThat(data.firstDate()).isEqualTo(LocalDate.of(2025, 1, 31));
        assertThat(data.schedule()).isEqualTo(new Schedule(Schedule.Unit.MONTHLY, 1, Schedule.LAST_DAY_OF_MONTH));
        assertThat(data.lastDate()).isNull();
        assertThat(data.nextDate()).isEqualTo(LocalDate.of(2026, 12, 31));
        assertThat(data.canChange()).isTrue();
        assertThat(data.canDelete()).isFalse();
    }

    @Test
    void dauerauftragWoechentlichMitEnde() {
        GVRDauerList.Dauer entry = new GVRDauerList.Dauer();
        entry.orderid = "A1";
        entry.other = other("Verein", "DE89370400440532013000");
        entry.value = new Value(new BigDecimal("5.00"), "EUR");
        entry.firstdate = date(2026, 1, 2);
        entry.timeunit = "W";
        entry.turnus = 2;
        entry.execday = 5;
        entry.lastdate = date(2026, 12, 25);

        StandingOrderData data = StandingOrderMapper.standingOrder(entry);

        assertThat(data.schedule().describe()).isEqualTo("alle 2 Wochen am Freitag");
        assertThat(data.lastDate()).isEqualTo(LocalDate.of(2026, 12, 25));
        assertThat(data.purpose()).isEmpty();
    }

    @Test
    void terminueberweisung() {
        GVRTermUebList.Entry entry = new GVRTermUebList.Entry();
        entry.orderid = "T9";
        entry.other = other("Stadtwerke", "DE89370400440532013000");
        entry.value = new Value(new BigDecimal("120.50"), "EUR");
        entry.addUsage("Abrechnung");
        entry.date = date(2026, 12, 20);
        entry.can_delete = true;

        ScheduledTransferData data = StandingOrderMapper.scheduledTransfer(entry);

        assertThat(data.orderId()).isEqualTo("T9");
        assertThat(data.executionDate()).isEqualTo(LocalDate.of(2026, 12, 20));
        assertThat(data.purpose()).isEqualTo("Abrechnung");
        assertThat(data.canDelete()).isTrue();
    }

    @Test
    void turnusGegenDieVorgabenDerBank() {
        Properties bpd = new Properties();
        bpd.setProperty("turnusmonths", "01030612");
        bpd.setProperty("dayspermonth", "01159899");
        bpd.setProperty("turnusweeks", "00");
        bpd.setProperty("daysperweek", "12345");

        assertThat(StandingOrderMapper.restrictionError(bpd, new Schedule(Schedule.Unit.MONTHLY, 3, 15))).isNull();
        assertThat(StandingOrderMapper.restrictionError(bpd, new Schedule(Schedule.Unit.MONTHLY, 1, 99))).isNull();
        assertThat(StandingOrderMapper.restrictionError(bpd, new Schedule(Schedule.Unit.MONTHLY, 2, 1)))
                .isEqualTo("Die Bank erlaubt diesen Turnus nicht. Erlaubt: alle 1, 3, 6, 12 Monate.");
        assertThat(StandingOrderMapper.restrictionError(bpd, new Schedule(Schedule.Unit.MONTHLY, 1, 10)))
                .startsWith("Die Bank erlaubt diesen Ausführungstag nicht. Erlaubt: 1, 15, 98, 99");
        assertThat(StandingOrderMapper.restrictionError(bpd, new Schedule(Schedule.Unit.WEEKLY, 7, 1))).isNull();
        assertThat(StandingOrderMapper.restrictionError(bpd, new Schedule(Schedule.Unit.WEEKLY, 1, 6)))
                .startsWith("Die Bank erlaubt diesen Wochentag nicht.");
        assertThat(StandingOrderMapper.restrictionError(null, new Schedule(Schedule.Unit.WEEKLY, 1, 6))).isNull();
    }
}
