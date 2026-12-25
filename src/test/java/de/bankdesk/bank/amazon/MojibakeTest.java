package de.bankdesk.bank.amazon;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class MojibakeTest {

    @Test
    void reparierDoppeltKodierteZeichen() {
        assertThat(Mojibake.repair("FunkkopfhÃ¶rer")).isEqualTo("Funkkopfhörer");
        assertThat(Mojibake.repair("groÃ\u009Fem Tank")).isEqualTo("großem Tank");
        assertThat(Mojibake.repair("RatschlÃ¤ge")).isEqualTo("Ratschläge");
        assertThat(Mojibake.repair("SoloÂ² HDTV")).isEqualTo("Solo² HDTV");
        assertThat(Mojibake.repair("Bohrer Ã¸ 6 mm")).isEqualTo("Bohrer ø 6 mm");
        // Windows-1252: „–“ (E2 80 93) als „â€““
        assertThat(Mojibake.repair("Englischâ€“Deutsch")).isEqualTo("Englisch–Deutsch");
    }

    @Test
    void richtigerTextBleibt() {
        assertThat(Mojibake.repair("Kopfhörer für Kühlschrank, Größe ½")).isEqualTo("Kopfhörer für Kühlschrank, Größe ½");
        assertThat(Mojibake.repair("Café À la carte")).isEqualTo("Café À la carte");
        assertThat(Mojibake.repair("Kühler groÃ\u009Fer")).isEqualTo("Kühler großer");
        assertThat(Mojibake.repair(null)).isNull();
    }
}
