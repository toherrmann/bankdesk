package de.bankdesk.ui;

import de.bankdesk.bank.TanContext;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class TanTargetTest {

    @Test
    void zugangBankBlzUndVerfahren() {
        TanTarget target = TanTarget.of(new TanContext("Geschäftskonto", "10040000", "photoTAN"), "Commerzbank");

        assertThat(target.heading()).isEqualTo("Geschäftskonto");
        assertThat(target.detail()).isEqualTo("Commerzbank · BLZ 10040000 · photoTAN");
        assertThat(target.windowTitle("TAN-Abfrage")).isEqualTo("TAN-Abfrage – Geschäftskonto");
    }

    @Test
    void bankNichtDoppeltWennImNamen() {
        TanTarget target = TanTarget.of(new TanContext("Commerzbank privat", "10040000", null), "Commerzbank");

        assertThat(target.heading()).isEqualTo("Commerzbank privat");
        assertThat(target.detail()).isEqualTo("BLZ 10040000");
    }

    @Test
    void ohneZugangsnamenDieBank() {
        TanTarget target = TanTarget.of(new TanContext(" ", "10040000", null), "Commerzbank");

        assertThat(target.heading()).isEqualTo("Commerzbank");
        assertThat(target.detail()).isEqualTo("BLZ 10040000");
    }

    @Test
    void ohneAngaben() {
        TanTarget target = TanTarget.of(TanContext.NONE, null);

        assertThat(target.heading()).isEqualTo("Bank");
        assertThat(target.detail()).isEmpty();
    }

    @org.junit.jupiter.api.Test
    void hinweisZurEinrichtungNurWennGesetzt() {
        assertThat(TanTarget.of(new TanContext("Commerzbank", "10040000", null), null).step()).isEmpty();
        assertThat(TanTarget.of(new TanContext("Commerzbank", "10040000", null).withStep("Einrichtung"), null).step())
                .isEqualTo("Einrichtung");
    }
}
