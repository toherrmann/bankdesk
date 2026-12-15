package de.bankdesk.bank.fints;

import org.junit.jupiter.api.Test;
import org.kapott.hbci.rewrite.RBankDeskSegmentProbe;

import static org.assertj.core.api.Assertions.assertThat;

class SegmentProbeTest {

    // Erfundene Nachricht: Kopf, BPD-Parameter, Kartenumsatz, normales Umsatzsegment
    private static final String MESSAGE = "HNHBK:1:3+000000000123+300+DIALOG+2'"
            + "HIKKUS:12:1:4+1+1+0+90:J:N'"
            + "HIKKU:5:1:3+5400000000001234+1200,50:EUR:D+20261201:20261203:12,34:EUR:D:Hotel ?+ Bar?:Berlin+@4@x'y:'"
            + "HIKAZ:6:7:3+@3@abc'";

    @Test
    void parameterMitWertenAntwortNurAlsStruktur() {
        assertThat(SegmentProbe.describe(MESSAGE)).containsExactly(
                "HIKKUS v1 1+1+0+90:J:N",
                "HIKKU v1 N16+Z7:A3:A1+N8:N8:Z5:A3:A1:A18+B3");
    }

    @Test
    void keineWerteAusAntwortenImLog() {
        String described = String.join("\n", SegmentProbe.describe(MESSAGE));

        assertThat(described).doesNotContain("5400000000001234", "1234", "Hotel", "Berlin", "12,34", "20261201");
    }

    @Test
    void elementklassen() {
        assertThat(SegmentProbe.shape("")).isEqualTo("-");
        assertThat(SegmentProbe.shape("J")).isEqualTo("J");
        assertThat(SegmentProbe.shape("EUR")).isEqualTo("A3");
        assertThat(SegmentProbe.shape("0,")).isEqualTo("Z2");
    }

    @Test
    void rewriterGibtNachrichtUnveraendertZurueckAuchBeiUnsinn() {
        RBankDeskSegmentProbe probe = new RBankDeskSegmentProbe();

        assertThat(probe.incomingClearText(MESSAGE, null)).isEqualTo(MESSAGE);
        assertThat(probe.incomingClearText("@99@", null)).isEqualTo("@99@");
        assertThat(probe.incomingClearText(null, null)).isNull();
    }
}
