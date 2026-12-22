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
        StatementChainSequence sequence = new StatementChainSequence(List.of(first, second));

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
        StatementChainSequence.Link link = new StatementChainSequence(List.of(new Konto())).current();
        assertThat(link.firstResult()).isNull();
        org.kapott.hbci.GV_Result.HBCIJobResult first = org.mockito.Mockito.mock(
                org.kapott.hbci.GV_Result.HBCIJobResult.class);
        link.recordResult(first);
        link.recordResult(org.mockito.Mockito.mock(org.kapott.hbci.GV_Result.HBCIJobResult.class));
        assertThat(link.firstResult()).isSameAs(first);
    }

    @Test
    void ohneKontenNicht() {
        assertThatThrownBy(() -> new StatementChainSequence(List.of())).isInstanceOf(IllegalArgumentException.class);
    }
}
