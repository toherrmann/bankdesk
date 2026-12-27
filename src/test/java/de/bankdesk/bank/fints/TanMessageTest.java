package de.bankdesk.bank.fints;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

/** Aufbau wie in hbci4j 4.1.18 ({@code HBCIPassportPinTan}): Name, Eingabehinweis, Leerzeile, Text der Bank. */
class TanMessageTest {

    private static final String BANK_TEXT = "Bitte prüfen Sie die auf Ihrem BestSign-Gerät dargestellten Informationen.";

    @Test
    void verfahrenStehtNurEinmal() {
        TanMessage message = TanMessage.parse("BestSign-Push\nBestSign-Push\n\n" + BANK_TEXT);

        assertThat(message.method()).isEqualTo("BestSign-Push");
        assertThat(message.text()).isEqualTo(BANK_TEXT);
    }

    @Test
    void textDerBankDarfLeerzeilenEnthalten() {
        TanMessage message = TanMessage.parse("pushTAN 2.0\nTAN eingeben\n\nErste Zeile\n\nZweite Zeile");

        assertThat(message.method()).isEqualTo("pushTAN 2.0");
        assertThat(message.text()).isEqualTo("Erste Zeile\n\nZweite Zeile");
    }

    @Test
    void ohneTextDerBankGiltDerEingabehinweis() {
        assertThat(TanMessage.parse("chipTAN\nTAN vom Generator eingeben\n\n").text()).isEqualTo("TAN vom Generator eingeben");
        assertThat(TanMessage.parse("BestSign-Push\nBestSign-Push\n\n").text()).isEmpty();
        assertThat(TanMessage.parse("BestSign-Push\nBestSign-Push\n\n").textOr("Vorgabe")).isEqualTo("Vorgabe");
    }

    @Test
    void andereNachrichtenBleibenUnveraendert() {
        assertThat(TanMessage.parse("Bitte TAN eingeben.")).isEqualTo(new TanMessage(null, "Bitte TAN eingeben."));
        assertThat(TanMessage.parse("a\nb\nc\n\nd")).isEqualTo(new TanMessage(null, "a\nb\nc\n\nd"));
        assertThat(TanMessage.parse(null)).isEqualTo(new TanMessage(null, ""));
        assertThat(TanMessage.parse("  ")).isEqualTo(new TanMessage(null, ""));
    }
}
