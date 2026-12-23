package de.bankdesk.service;

import org.junit.jupiter.api.Test;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class LedgerAccountFilterTest {

    private static final LedgerAccountView BANK = new LedgerAccountView(1L, "1200", "Bank");
    private static final LedgerAccountView MIETE = new LedgerAccountView(2L, "4210", "Miete");
    private static final LedgerAccountView BUERO = new LedgerAccountView(3L, "4930", "Bürobedarf");
    private static final LedgerAccountView MIETE_BUERO = new LedgerAccountView(4L, "4211", "Miete Büro");
    private static final List<LedgerAccountView> ALL = List.of(BANK, MIETE, BUERO, MIETE_BUERO);

    private static List<LedgerAccountView> filter(String input) {
        return ALL.stream().filter(LedgerAccountFilter.of(input)).toList();
    }

    @Test
    void wenigerAlsZweiZeichenFiltertNicht() {
        assertThat(LedgerAccountFilter.of(null).active()).isFalse();
        assertThat(LedgerAccountFilter.of("").active()).isFalse();
        assertThat(LedgerAccountFilter.of(" m ").active()).isFalse();
        assertThat(filter("m")).isEqualTo(ALL);
        assertThat(LedgerAccountFilter.of("mi").active()).isTrue();
    }

    @Test
    void bezeichnungEnthaeltAlleWoerterOhneGrossKleinschreibung() {
        assertThat(filter("MIE")).containsExactly(MIETE, MIETE_BUERO);
        assertThat(filter("büro miete")).containsExactly(MIETE_BUERO);
        assertThat(filter("bedarf")).containsExactly(BUERO);
        assertThat(filter("xyz")).isEmpty();
    }

    @Test
    void ziffernSuchenAmAnfangDerKontonummer() {
        assertThat(filter("42")).containsExactly(MIETE, MIETE_BUERO);
        assertThat(filter("4210")).containsExactly(MIETE);
        assertThat(filter("10")).isEmpty();
        assertThat(filter("42 büro")).containsExactly(MIETE_BUERO);
    }
}
