package de.bankdesk.domain;

import org.junit.jupiter.api.Test;

import java.math.BigDecimal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class AmountsTest {

    @Test
    void liestDeutscheSchreibweise() {
        assertThat(Amounts.parse("1.234,56")).isEqualByComparingTo("1234.56");
        assertThat(Amounts.parse("12,5")).isEqualByComparingTo("12.50");
        assertThat(Amounts.parse(" 7 ")).isEqualByComparingTo("7");
        assertThat(Amounts.parse("-3,50")).isEqualByComparingTo("-3.50");
        assertThat(Amounts.parse("1234,56 €")).isEqualByComparingTo("1234.56");
    }

    @Test
    void liefertImmerZweiNachkommastellen() {
        assertThat(Amounts.parse("7").scale()).isEqualTo(2);
    }

    @Test
    void lehntMehrAlsZweiNachkommastellenAb() {
        assertThatThrownBy(() -> Amounts.parse("1,234"))
                .isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void lehntUnsinnAb() {
        assertThatThrownBy(() -> Amounts.parse("abc")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Amounts.parse("")).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> Amounts.parse("1,2,3")).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void formatiertMitWaehrung() {
        assertThat(Amounts.format(new BigDecimal("-1234.5"), "EUR")).isEqualTo("-1.234,50 €");
        assertThat(Amounts.format(new BigDecimal("10"), "USD")).isEqualTo("10,00 USD");
        assertThat(Amounts.format(null, "EUR")).isEmpty();
    }
}
