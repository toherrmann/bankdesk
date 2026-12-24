package de.bankdesk.service.filter;

import org.junit.jupiter.api.Test;

import java.util.regex.PatternSyntaxException;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class PurposeReplacementTest {

    private static final String TELEKOM = "Festnetz Vertragskonto 4725747165 RG 7395190172/09.12.2026";

    @Test
    void beispielDesBenutzers() {
        assertThat(PurposeReplacement.compile(".*RG (\\d+).*", "Mobilfunk ReNr $1").apply(TELEKOM))
                .isEqualTo("Mobilfunk ReNr 7395190172");
    }

    @Test
    void wieSedNurDerTrefferWirdErsetzt() {
        assertThat(PurposeReplacement.compile(".*RG (\\d+)", "Mobilfunk ReNr $1").apply(TELEKOM))
                .isEqualTo("Mobilfunk ReNr 7395190172/09.12.2026");
    }

    @Test
    void alleTrefferWerdenErsetzt() {
        assertThat(PurposeReplacement.compile("\\d{5,}", "#").apply(TELEKOM))
                .isEqualTo("Festnetz Vertragskonto # RG #/09.12.2026");
    }

    @Test
    void grossUndKleinschreibungZaehltNicht() {
        assertThat(PurposeReplacement.compile("festnetz", "Telefon").apply(TELEKOM)).startsWith("Telefon Vertragskonto");
    }

    @Test
    void benannteGruppeUndDollarzeichen() {
        assertThat(PurposeReplacement.compile(".*RG (?<nr>\\d+).*", "\\$ ${nr}").apply(TELEKOM))
                .isEqualTo("$ 7395190172");
    }

    @Test
    void ohneTrefferLeeresOderGleichesErgebnisKeineAenderung() {
        assertThat(PurposeReplacement.compile("Miete", "X").apply(TELEKOM)).isNull();
        assertThat(PurposeReplacement.compile(".*", "").apply(TELEKOM)).isNull();
        assertThat(PurposeReplacement.compile("(Festnetz)", "$1").apply(TELEKOM)).isNull();
        assertThat(PurposeReplacement.compile("x", "y").apply(null)).isNull();
    }

    @Test
    void leereErsetzungLoeschtDieTreffer() {
        assertThat(PurposeReplacement.compile("/\\d{2}\\.\\d{2}\\.\\d{4}", null).apply(TELEKOM))
                .isEqualTo("Festnetz Vertragskonto 4725747165 RG 7395190172");
    }

    @Test
    void ergebnisWirdAufZweitausendZeichenGekuerzt() {
        String result = PurposeReplacement.compile("x", "y".repeat(3000)).apply("x");
        assertThat(result).hasSize(PurposeReplacement.MAX_LENGTH);
    }

    @Test
    void fehlerhafteErsetzungenUndMuster() {
        assertThatThrownBy(() -> PurposeReplacement.compile("RG (\\d+)", "$2"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("$2");
        assertThatThrownBy(() -> PurposeReplacement.compile("RG (\\d+)", "${nr}"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("${nr}");
        assertThatThrownBy(() -> PurposeReplacement.compile("RG", "Preis $"))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining("endet mit „$“");
        assertThatThrownBy(() -> PurposeReplacement.compile("RG", "a\\"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PurposeReplacement.compile("RG", "$x"))
                .isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> PurposeReplacement.compile("(", "x")).isInstanceOf(PatternSyntaxException.class);
    }

    @Test
    void mehrstelligeGruppennummerWieMatcher() {
        // $10 bei nur einer Gruppe: Gruppe 1, gefolgt von „0“ (wie java.util.regex.Matcher)
        assertThat(PurposeReplacement.compile("RG (\\d+).*", "Nr $10").apply("RG 7"))
                .isEqualTo("Nr 70");
    }
}
