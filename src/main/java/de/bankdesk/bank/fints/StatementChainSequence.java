package de.bankdesk.bank.fints;

import org.kapott.hbci.GV_Result.HBCIJobResult;
import org.kapott.hbci.structures.Konto;

import java.util.List;

/**
 * Mehrere Konten mit Kontoauszugs-Kette ({@link StatementChain}) nacheinander im selben Dialog: Endet die Kette eines
 * Kontos, beginnt die des nächsten mit der nächsten Nachricht. So bleibt es bei der TAN des Dialogaufbaus für alle
 * Konten eines Zugangs. Nacheinander statt gleichzeitig, weil hbci4j die Folgejobs aus {@code redo()} ohne Prüfung der
 * BPD-Grenzen (Aufträge je Nachricht) in eine gemeinsame Nachricht legt; so steht immer nur ein Kettenjob in einer
 * Nachricht, wie beim Abruf eines Kontos. UNGEPRÜFT (gegen echte Bank): mehrere Konten in einer Kette.
 *
 * <p>Nicht threadsicher; lebt nur während eines {@code execute()} im Arbeits-Thread von hbci4j.
 */
public final class StatementChainSequence {

    /** Ein Konto der Abfolge mit seiner Kette. */
    public static final class Link {
        private final Konto account;
        private final StatementChain chain = new StatementChain();
        private HBCIJobResult firstResult;

        Link(Konto account) {
            this.account = account;
        }

        public Konto account() {
            return account;
        }

        public StatementChain chain() {
            return chain;
        }

        /** Ergebnis des ersten Abrufs dieses Kontos; {@code null}, wenn er nie zurückkam. */
        public HBCIJobResult firstResult() {
            return firstResult;
        }

        /** Merkt sich das Ergebnis des ersten Abrufs (für Fehlermeldung und Hinweise der Bank). */
        public void recordResult(HBCIJobResult result) {
            if (firstResult == null) {
                firstResult = result;
            }
        }
    }

    private final List<Link> links;
    private int index;

    public StatementChainSequence(List<Konto> accounts) {
        if (accounts.isEmpty()) {
            throw new IllegalArgumentException("Keine Konten für die Kontoauszugs-Kette.");
        }
        this.links = accounts.stream().map(Link::new).toList();
    }

    /** Das Konto, dessen Kette gerade läuft; {@code null}, wenn alle fertig sind. */
    public Link current() {
        return index < links.size() ? links.get(index) : null;
    }

    /** Wechselt zum nächsten Konto; {@code null}, wenn keins mehr kommt. */
    public Link advance() {
        if (index < links.size()) {
            index++;
        }
        return current();
    }

    /** Alle Konten in der Reihenfolge der Abfolge. */
    public List<Link> links() {
        return links;
    }
}
