package de.bankdesk.domain;

import de.speedbanking.iban.Iban;
import de.speedbanking.iban.IbanBuilder;
import de.speedbanking.iban.IbanRegistry;
import org.junit.jupiter.api.Test;

import static org.assertj.core.api.Assertions.assertThat;

class IbansTest {

    @Test
    void akzeptiertGueltigeIbanMitLeerzeichenUndKleinbuchstaben() {
        assertThat(Ibans.normalize(" de89 3704 0044 0532 0130 00 ")).isEqualTo("DE89370400440532013000");
        assertThat(Ibans.isValid(" de89 3704 0044 0532 0130 00 ")).isTrue();
    }

    @Test
    void erkenntFalschePruefziffer() {
        assertThat(Ibans.isValid("DE88370400440532013000")).isFalse();
    }

    @Test
    void erkenntFalscheLaengeFuerDeutschland() {
        assertThat(Ibans.isValid("DE8937040044053201300")).isFalse();
    }

    @Test
    void erkenntUngueltigeZeichenUndLeereEingabe() {
        assertThat(Ibans.isValid("DE89-3704-0044-0532-0130-00")).isFalse();
        assertThat(Ibans.isValid("")).isFalse();
        assertThat(Ibans.isValid(null)).isFalse();
    }

    @Test
    void akzeptiertAuslaendischeIban() {
        assertThat(Ibans.isValid("GB82 WEST 1234 5698 7654 32")).isTrue();
        assertThat(Ibans.isValid("AT61 1904 3002 3457 3201")).isTrue();
    }

    @Test
    void formatiertBeliebigeEingabeOhneFehler() {
        assertThat(Ibans.format("de89370400440532013000")).isEqualTo("DE89 3704 0044 0532 0130 00");
        assertThat(Ibans.format("DE89 3704 0044 0532 0130 00")).isEqualTo("DE89 3704 0044 0532 0130 00");
        assertThat(Ibans.format(null)).isEmpty();
        assertThat(Ibans.format("")).isEmpty();
    }

    /** Sichert ab, dass der Builder der Library kurze Kontonummern links mit Nullen auffüllt (Mock-Bank). */
    @Test
    void libraryBerechnetDeutscheIbanAusBlzUndKontonummer() {
        IbanBuilder.StandardIbanBuilder builder = IbanRegistry.DE.builder();
        Iban iban = builder.bankCode("37040044").accountNumber("532013000").build();

        assertThat(iban.toString()).isEqualTo("DE89370400440532013000");
    }

    @Test
    void kennungOhneIbanBleibtUnveraendert() {
        assertThat(Ibans.formatIdentifier("erika@example.org")).isEqualTo("erika@example.org");
        assertThat(Ibans.normalizeIdentifier(" erika@example.org ")).isEqualTo("erika@example.org");
        assertThat(Ibans.formatIdentifier("de89370400440532013000")).isEqualTo("DE89 3704 0044 0532 0130 00");
        assertThat(Ibans.formatIdentifier("4111111111111111")).isEqualTo("4111 1111 1111 1111");
        assertThat(Ibans.normalizeIdentifier("4111 1111 1111 1111")).isEqualTo("4111111111111111");
        assertThat(Ibans.formatIdentifier(null)).isEmpty();
    }
}
