package de.bankdesk.bank.fints;

import de.bankdesk.bank.StatementData;
import org.junit.jupiter.api.Test;
import org.kapott.hbci.GV_Result.GVRKontoauszug.GVRKontoauszugEntry;

import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;

class StatementChainTest {

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static GVRKontoauszugEntry entry(int number, boolean receipt) {
        GVRKontoauszugEntry entry = new GVRKontoauszugEntry();
        entry.setData(bytes("%PDF- Auszug " + number));
        entry.setYear(2025);
        entry.setNumber(number);
        if (receipt) {
            entry.setReceipt(bytes("Q" + number));
        }
        return entry;
    }

    /**
     * Spielt den Dialog wie hbci4j ab: Abruf → Quittung → Abruf …, mit einer Bank wie der Commerzbank (je Abruf der
     * älteste nicht quittierte Auszug). Liefert die Folge der Nachrichten.
     */
    private static List<String> run(StatementChain chain, List<Integer> open) {
        List<String> messages = new ArrayList<>();
        StatementChain.Step step = StatementChain.Step.FETCH;
        while (step != StatementChain.Step.STOP) {
            if (step == StatementChain.Step.FETCH) {
                messages.add("HKEKA");
                step = chain.afterStatement(open.isEmpty() ? List.of() : List.of(entry(open.getFirst(), true)), true,
                        null);
            } else {
                byte[] receipt = chain.nextReceipt();
                messages.add("HKQTG " + new String(receipt, StandardCharsets.ISO_8859_1));
                open.removeIf(number -> Arrays.equals(bytes("Q" + number), receipt));
                step = chain.afterReceipt(receipt, true, null);
            }
        }
        return messages;
    }

    @Test
    void holtUndQuittiertAlleImSelbenDialog() {
        StatementChain chain = new StatementChain();

        List<String> messages = run(chain, new ArrayList<>(List.of(6, 7, 8)));

        assertThat(messages).containsExactly("HKEKA", "HKQTG Q6", "HKEKA", "HKQTG Q7", "HKEKA", "HKQTG Q8", "HKEKA");
        assertThat(chain.statements()).extracting(StatementData::number).containsExactly(6, 7, 8);
        assertThat(chain.confirmed()).containsExactly(bytes("Q6"), bytes("Q7"), bytes("Q8"));
        assertThat(chain.fetches()).isEqualTo(4);
        assertThat(chain.stopped()).isTrue();
        assertThat(chain.warnings()).isEmpty();
    }

    @Test
    void ohneOffeneAuszuegeEinAbruf() {
        StatementChain chain = new StatementChain();

        assertThat(run(chain, new ArrayList<>())).containsExactly("HKEKA");
        assertThat(chain.statements()).isEmpty();
    }

    @Test
    void fehlerImErstenAbrufOhneHinweis() {
        StatementChain chain = new StatementChain();

        assertThat(chain.afterStatement(List.of(), false, "9010 Fehler")).isEqualTo(StatementChain.Step.STOP);
        // Den Fehler meldet der Aufrufer (requireOk)
        assertThat(chain.warnings()).isEmpty();
        assertThat(chain.stopped()).isTrue();
    }

    @Test
    void fehlerImSpaeterenAbrufBehaeltDasBisherige() {
        StatementChain chain = new StatementChain();
        assertThat(chain.afterStatement(List.of(entry(6, true)), true, null)).isEqualTo(StatementChain.Step.RECEIPT);
        assertThat(chain.afterReceipt(chain.nextReceipt(), true, null)).isEqualTo(StatementChain.Step.FETCH);

        assertThat(chain.afterStatement(List.of(), false, " ")).isEqualTo(StatementChain.Step.STOP);

        assertThat(chain.statements()).hasSize(1);
        assertThat(chain.confirmed()).containsExactly(bytes("Q6"));
        assertThat(chain.warnings()).singleElement().asString()
                .contains("nach 1 Auszug").contains("ohne Angabe der Bank").contains("nächsten Abruf");
    }

    @Test
    void abgelehnteQuittungBeendetDieKette() {
        StatementChain chain = new StatementChain();
        chain.afterStatement(List.of(entry(6, true)), true, null);

        assertThat(chain.afterReceipt(chain.nextReceipt(), false, "9210 Quittung unbekannt"))
                .isEqualTo(StatementChain.Step.STOP);

        assertThat(chain.confirmed()).isEmpty();
        assertThat(chain.statements()).hasSize(1);
        assertThat(chain.warnings()).singleElement().asString().contains("9210");
    }

    @Test
    void wiederholterAuszugBeendetDieKette() {
        StatementChain chain = new StatementChain();
        chain.afterStatement(List.of(entry(6, true)), true, null);
        chain.afterReceipt(chain.nextReceipt(), true, null);

        assertThat(chain.afterStatement(List.of(entry(6, true)), true, null)).isEqualTo(StatementChain.Step.STOP);
        assertThat(chain.statements()).hasSize(1);
    }

    @Test
    void auszugOhneQuittungBeendetDieKette() {
        StatementChain chain = new StatementChain();

        assertThat(chain.afterStatement(List.of(entry(6, false), entry(7, false)), true, null))
                .isEqualTo(StatementChain.Step.STOP);
        assertThat(chain.statements()).hasSize(2);
    }

    @Test
    void mehrereAuszuegeEinerAntwortWerdenNacheinanderQuittiert() {
        StatementChain chain = new StatementChain();

        assertThat(chain.afterStatement(List.of(entry(6, true), entry(7, true)), true, null))
                .isEqualTo(StatementChain.Step.RECEIPT);
        assertThat(chain.nextReceipt()).isEqualTo(bytes("Q6"));
        assertThat(chain.afterReceipt(bytes("Q6"), true, null)).isEqualTo(StatementChain.Step.RECEIPT);
        assertThat(chain.nextReceipt()).isEqualTo(bytes("Q7"));
        assertThat(chain.afterReceipt(bytes("Q7"), true, null)).isEqualTo(StatementChain.Step.FETCH);
    }

    @Test
    void ohnePdfEinHinweis() {
        StatementChain chain = new StatementChain();
        GVRKontoauszugEntry mt940 = new GVRKontoauszugEntry();
        mt940.setData(bytes(":20:STARTUMS"));

        assertThat(chain.afterStatement(List.of(mt940), true, null)).isEqualTo(StatementChain.Step.STOP);
        assertThat(chain.warnings()).singleElement().asString().contains("kein PDF");
    }

    @Test
    void obergrenzeHaeltNachDerQuittungAn() {
        StatementChain chain = new StatementChain();
        List<Integer> open = new ArrayList<>();
        for (int i = 1; i <= StatementChain.MAX_STATEMENTS + 5; i++) {
            open.add(i);
        }

        List<String> messages = run(chain, open);

        assertThat(chain.statements()).hasSize(StatementChain.MAX_STATEMENTS);
        assertThat(chain.confirmed()).hasSize(StatementChain.MAX_STATEMENTS);
        assertThat(messages.getLast()).startsWith("HKQTG");
        assertThat(chain.warnings()).singleElement().asString().contains("nächsten Abruf");
    }
}
