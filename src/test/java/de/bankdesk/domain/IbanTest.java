package de.bankdesk.domain;

import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class IbanTest {

    @Test
    void akzeptiertGueltigeIbanMitLeerzeichenUndKleinbuchstaben() {
        Iban iban = Iban.parse(" de89 3704 0044 0532 0130 00 ");

        assertThat(iban.value()).isEqualTo("DE89370400440532013000");
        assertThat(iban.formatted()).isEqualTo("DE89 3704 0044 0532 0130 00");
    }

    @Test
    void erkenntFalschePruefziffer() {
        assertThat(Iban.isValid("DE88370400440532013000")).isFalse();
        assertThatThrownBy(() -> Iban.parse("DE88370400440532013000"))
                .isInstanceOf(IllegalArgumentException.class)
                .hasMessageContaining("Prüfziffer");
    }

    @Test
    void erkenntFalscheLaengeFuerDeutschland() {
        assertThat(Iban.isValid("DE8937040044053201300")).isFalse();
    }

    @Test
    void erkenntUngueltigeZeichenUndLeereEingabe() {
        assertThat(Iban.isValid("DE89-3704-0044-0532-0130-00")).isFalse();
        assertThat(Iban.isValid("")).isFalse();
        assertThat(Iban.isValid(null)).isFalse();
    }

    @Test
    void akzeptiertAuslaendischeIban() {
        assertThat(Iban.isValid("GB82 WEST 1234 5698 7654 32")).isTrue();
        assertThat(Iban.isValid("AT61 1904 3002 3457 3201")).isTrue();
    }

    @Test
    void berechnetDeutscheIbanAusBlzUndKontonummer() {
        assertThat(Iban.german("37040044", "532013000").value()).isEqualTo("DE89370400440532013000");
    }

    @Test
    void formatiertBeliebigeEingabeOhneFehler() {
        assertThat(Iban.format("de89370400440532013000")).isEqualTo("DE89 3704 0044 0532 0130 00");
        assertThat(Iban.format(null)).isEmpty();
    }
}
