package de.bankdesk.bank.fints;

import org.junit.jupiter.api.Test;
import org.kapott.hbci.manager.MsgGen;
import org.kapott.hbci.protocol.SEG;

import java.io.InputStream;
import java.util.Hashtable;

import static org.assertj.core.api.Assertions.assertThat;

/**
 * Antwort HIKKU im Aufbau der Deutschen Bank (15.12.2026, Struktur aus der Diagnose; Werte erfunden) lässt sich mit
 * der erweiterten Syntax lesen.
 */
class CardResponseParseTest {

    static final String ENTRY = "5400000000001234:20261201:20261202:20261130:20261202:12,34:EUR:D::12,34:EUR:D:"
            + "KARTENZAHLUNG HOTEL MARKT:::::::::HOTEL MARKT::J:1234567890123456::::";

    static final String SEGMENT = "HIKKU:5:1:3+5400000000001234+1234567+D:0,:EUR:20261215:083000+20261130++"
            + ENTRY + "+" + ENTRY + "'";

    @Test
    void liestAntwortImAufbauDerDeutschenBank() throws Exception {
        String path = FinTsBankConnector.CARD_SYNTAX_PATH + "hbci-300.xml";
        try (InputStream syntax = getClass().getClassLoader().getResourceAsStream(path)) {
            MsgGen gen = new MsgGen(syntax);
            StringBuffer data = new StringBuffer(SEGMENT);
            SEG seg = new SEG("KartenUmsatzRes1", "KartenUmsatzRes1", "Test", (char) 0, 0, data, data.length(),
                    gen.getSyntax(), new Hashtable<>(), new Hashtable<>());
            Hashtable<String, String> values = new Hashtable<>();
            seg.extractValues(values);
            java.util.Properties data2 = new java.util.Properties();
            data2.putAll(values);
            CardStatementResult result = new CardStatementResult();
            result.addSegment(data2, "Test.KartenUmsatzRes1");

            CardStatements.Statement statement = CardStatements.read(result.segments(), "EUR");

            assertThat(statement.booked()).hasSize(2).allSatisfy(booking -> {
                assertThat(booking.bookingDate()).isEqualTo(java.time.LocalDate.of(2026, 12, 2));
                assertThat(booking.amount()).isEqualByComparingTo("-12.34");
                assertThat(booking.purpose()).isEqualTo("KARTENZAHLUNG HOTEL MARKT");
                assertThat(booking.counterpartyName()).isEqualTo("HOTEL MARKT");
                assertThat(booking.bankReference()).isEqualTo("1234567890123456");
            });
            assertThat(statement.balance().amount()).isEqualByComparingTo("0");
            assertThat(statement.skipped()).isZero();
        }
    }
}
