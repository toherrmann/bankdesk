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

            // Deutsche Bank: 29 Felder je Umsatz (15.12.2026)
            org.w3c.dom.NodeList degs = gen.getSyntax().getElementsByTagName("DEGdef");
            int fields = 0;
            for (int i = 0; i < degs.getLength(); i++) {
                org.w3c.dom.Element deg = (org.w3c.dom.Element) degs.item(i);
                if ("KartenUmsatzEintrag1".equals(deg.getAttribute("id"))) {
                    fields = deg.getElementsByTagName("DE").getLength();
                }
            }
            assertThat(fields).isGreaterThanOrEqualTo(29);
        }
    }
}
