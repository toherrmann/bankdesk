package de.bankdesk.service.filter;

import org.junit.jupiter.api.Test;

import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

/** Alle Beispiele sind erfunden. */
class SepaPurposeTest {

    @Test
    void ueberweisungMitNotProvided() {
        SepaPurpose p = SepaPurpose.parse("EREF+NOTPROVIDED SVWZ+Miete Dezember 2026 Whg. 3");

        assertThat(p.text()).isEqualTo("Miete Dezember 2026 Whg. 3");
        assertThat(p.endToEndRef()).isNull();
    }

    @Test
    void lastschriftMitAllenAngaben() {
        SepaPurpose p = SepaPurpose.parse("EREF+ABC-123 KREF+K-77 MREF+M-2024-001 CRED+DE98ZZZ09999999999 "
                + "SVWZ+Beitrag 12/2026 ABWA+Muster Inkasso ABWE+Stadtwerke Musterstadt IBAN+DE40123456780000123456 "
                + "BIC+TESTDEFFXXX");

        assertThat(p).isEqualTo(new SepaPurpose("Beitrag 12/2026", "ABC-123", "K-77", "M-2024-001",
                "DE98ZZZ09999999999", "Muster Inkasso", "Stadtwerke Musterstadt"));
    }

    @Test
    void ohneSvwzDerTextVorDemErstenKuerzel() {
        assertThat(SepaPurpose.parse("Kartenzahlung Bäckerei EREF+1234").text()).isEqualTo("Kartenzahlung Bäckerei");
        assertThat(SepaPurpose.parse("EREF+1234").text()).isEmpty();
        assertThat(SepaPurpose.parse("Lohn  12/2026 SVWZ+Gehalt").text()).isEqualTo("Lohn 12/2026 Gehalt");
    }

    @Test
    void ohneKuerzelBleibtDerText() {
        assertThat(SepaPurpose.parse("  Gehalt\nDezember  ")).isEqualTo(
                new SepaPurpose("Gehalt Dezember", null, null, null, null, null, null));
        assertThat(SepaPurpose.parse(null).text()).isEmpty();
        // Kürzel mitten im Wort zählen nicht
        assertThat(SepaPurpose.parse("Fahrradladen BICYCLE+ Zubehör").text()).isEqualTo("Fahrradladen BICYCLE+ Zubehör");
    }

    @Test
    void zeilenMit27ZeichenWerdenOhneLeerzeichenVerbunden() {
        List<String> lines = Arrays.asList(
                "EREF+NOTPROVIDED",
                "SVWZ+Miete Dezember 2026 Wo", // 27 Zeichen, Wort getrennt
                "hnung 3 Musterstrasse 1",
                null,
                "MREF+M-1");

        String joined = SepaPurpose.joinLines(lines);

        assertThat(joined).isEqualTo("EREF+NOTPROVIDED SVWZ+Miete Dezember 2026 Wohnung 3 Musterstrasse 1 MREF+M-1");
        assertThat(SepaPurpose.parse(joined).text()).isEqualTo("Miete Dezember 2026 Wohnung 3 Musterstrasse 1");
    }

    @Test
    void volleZeileMitLeerzeichenAmEndeOderKuerzelAmAnfangDerNaechsten() {
        assertThat(SepaPurpose.joinLines(List.of("SVWZ+Miete Dezember 2026 ", "Wohnung")))
                .isEqualTo("SVWZ+Miete Dezember 2026 Wohnung");
        assertThat(SepaPurpose.joinLines(List.of("EREF+ABCDEFGHIJKLMNOPQRSTUV", "SVWZ+Miete")))
                .isEqualTo("EREF+ABCDEFGHIJKLMNOPQRSTUV SVWZ+Miete");
        assertThat(SepaPurpose.joinLines(List.of())).isEmpty();
    }
}
