package de.bankdesk.bank.fints;

import org.junit.jupiter.api.Test;
import org.kapott.hbci.structures.Konto;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StatementChainSequenceTest {

    @Test
    void kontenNacheinanderJeEigeneKette() {
        Konto first = new Konto();
        Konto second = new Konto();
        StatementChainSequence sequence = new StatementChainSequence(List.of(new StatementChainSequence.Member(first, false),
                new StatementChainSequence.Member(second, false)));

        StatementChainSequence.Link a = sequence.current();
        assertThat(a.account()).isSameAs(first);
        // Erster Abruf des ersten Kontos scheitert: nur dieses Konto ist betroffen
        assertThat(a.chain().afterStatement(List.of(), false, "9010")).isEqualTo(StatementChain.Step.STOP);
        assertThat(a.chain().warnings()).isEmpty();

        StatementChainSequence.Link b = sequence.advance();
        assertThat(b.account()).isSameAs(second);
        assertThat(b.chain()).isNotSameAs(a.chain());
        assertThat(b.chain().afterStatement(List.of(), true, null)).isEqualTo(StatementChain.Step.STOP);
        assertThat(b.chain().stopped()).isTrue();

        assertThat(sequence.advance()).isNull();
        assertThat(sequence.advance()).isNull();
        assertThat(sequence.links()).containsExactly(a, b);
    }

    @Test
    void erstesErgebnisBleibt() {
        StatementChainSequence.Link link = new StatementChainSequence(List.of(
                new StatementChainSequence.Member(new Konto(), false))).current();
        assertThat(link.firstResult()).isNull();
        org.kapott.hbci.GV_Result.HBCIJobResult first = org.mockito.Mockito.mock(
                org.kapott.hbci.GV_Result.HBCIJobResult.class);
        link.recordResult(first);
        link.recordResult(org.mockito.Mockito.mock(org.kapott.hbci.GV_Result.HBCIJobResult.class));
        assertThat(link.firstResult()).isSameAs(first);
    }

    @Test
    void pdfKontenQuittierenOhneErneutenAbruf() {
        StatementChainSequence.Link link = new StatementChainSequence(List.of(
                new StatementChainSequence.Member(new Konto(), true))).current();
        assertThat(link.pdfJob()).isTrue();
        StatementChain chain = link.chain();
        org.kapott.hbci.GV_Result.GVRKontoauszug.GVRKontoauszugEntry entry =
                new org.kapott.hbci.GV_Result.GVRKontoauszug.GVRKontoauszugEntry();
        entry.setData("%PDF-1.4 Auszug".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
        entry.setReceipt("Q1".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));

        assertThat(chain.afterStatement(List.of(entry), true, null)).isEqualTo(StatementChain.Step.RECEIPT);
        assertThat(chain.afterReceipt(chain.nextReceipt(), true, null)).isEqualTo(StatementChain.Step.STOP);
        assertThat(chain.stopped()).isTrue();
        assertThat(chain.confirmed()).hasSize(1);
        assertThat(chain.fetches()).isEqualTo(1);
    }

    @Test
    void ohneKontenNicht() {
        assertThatThrownBy(() -> new StatementChainSequence(List.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
