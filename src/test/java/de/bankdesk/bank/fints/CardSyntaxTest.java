package de.bankdesk.bank.fints;

import org.junit.jupiter.api.Test;
import org.kapott.hbci.manager.MsgGen;

import java.io.InputStream;

import static org.assertj.core.api.Assertions.assertThat;

/** Die beim Build erweiterte hbci4j-Syntax lässt sich laden und kennt HKKKU neben den Jobs von hbci4j. */
class CardSyntaxTest {

    @Test
    void erweiterteSyntaxKenntKartenumsaetze() throws Exception {
        String path = FinTsBankConnector.CARD_SYNTAX_PATH + "hbci-300.xml";
        try (InputStream syntax = getClass().getClassLoader().getResourceAsStream(path)) {
            assertThat(syntax).as(path).isNotNull();
            MsgGen gen = new MsgGen(syntax);

            assertThat(gen.getLowlevelGVs()).containsKeys("KartenUmsatz", "KreditkartenUmsatz", "KUmsZeit", "Saldo");
            assertThat(gen.getLowlevelGVs().get("KartenUmsatz")).containsExactly("1");
            assertThat(gen.getGVParameterNames("KartenUmsatz", "1"))
                    .anyMatch(name -> name.endsWith("cardnumber"))
                    .anyMatch(name -> name.endsWith("startdate"));
        }
    }
}
