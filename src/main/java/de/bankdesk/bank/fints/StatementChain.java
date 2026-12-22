package de.bankdesk.bank.fints;

import de.bankdesk.bank.StatementData;
import org.kapott.hbci.GV_Result.GVRKontoauszug.GVRKontoauszugEntry;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Deque;
import java.util.List;

/**
 * Ablauf „Auszug abrufen → quittieren → nächsten abrufen“ innerhalb <b>eines</b> FinTS-Dialogs. Die Jobs
 * {@code GVKontoauszugKette} und {@code GVQuittungKette} (hbci4j-Erweiterung) melden hier ihr Ergebnis und erfahren,
 * was als Nächstes kommt; hbci4j schickt den Folgejob als weitere Nachricht im selben Dialog ({@code redo()}). So
 * braucht es nur die TAN des Dialogaufbaus statt einer je Auszug.
 *
 * <p>GEPRÜFT (Commerzbank, 22.12.2026): je HKEKA genau ein Auszug, der älteste nicht quittierte; TAN nur beim
 * Dialogaufbau, nicht für HKEKA oder HKQTG. GEPRÜFT (Commerzbank, 22.12.2026): Die Bank nimmt die Kette im selben
 * Dialog ohne weitere TAN an und liefert nach jeder Quittung den nächsten Auszug (9 Abrufe, 8 Quittungen, 8 Auszüge,
 * eine photoTAN); ist keiner mehr offen, antwortet sie ohne Fehler und ohne Auszug, die Kette endet regulär.
 *
 * <p>Nicht threadsicher; lebt nur während eines {@code execute()} im Arbeits-Thread von hbci4j.
 */
public final class StatementChain {

    /** Obergrenze je Dialog, damit eine Bank, die immer wieder etwas Neues liefert, keine Endlosschleife auslöst. */
    public static final int MAX_STATEMENTS = 24;

    /** Was als Nächstes an die Bank geht. */
    public enum Step {
        /** Quittung {@link #nextReceipt()} senden. */
        RECEIPT,
        /** Nächsten Auszug abrufen. */
        FETCH,
        /** Fertig, keine weitere Nachricht. */
        STOP
    }

    /** Nach den Quittungen erneut abrufen (HKEKA, ein Auszug je Anfrage) oder aufhören (HKEKP, alle auf einmal)? */
    private final boolean refetch;
    private final List<StatementData> statements = new ArrayList<>();
    private final List<byte[]> confirmed = new ArrayList<>();
    private final List<String> warnings = new ArrayList<>();
    private final Deque<byte[]> receiptsToSend = new ArrayDeque<>();
    private byte[] nextReceipt;
    private int fetches;
    private boolean stopped;

    /** Kette für HKEKA: abrufen, quittieren, erneut abrufen, bis nichts Neues kommt. */
    public StatementChain() {
        this(true);
    }

    /**
     * @param refetch {@code false} für HKEKP: Die Bank liefert alle Auszüge mit einem Abruf (mit Folgeseiten), danach
     *                gehen nur noch deren Quittungen im selben Dialog an die Bank
     */
    public StatementChain(boolean refetch) {
        this.refetch = refetch;
    }

    /**
     * Ergebnis eines Abrufs (HKEKA, nach allen Folgeseiten bei 3040).
     *
     * @param entries Einträge des Jobs, auch schon gemeldete (werden über das PDF erkannt)
     * @param ok      hat die Bank den Abruf angenommen?
     * @param error   Fehlertext für den Hinweis, wenn nicht
     */
    public Step afterStatement(List<GVRKontoauszugEntry> entries, boolean ok, String error) {
        fetches++;
        if (!ok) {
            // Der erste Abruf wird vom Aufrufer als Fehler gemeldet; spätere enden mit einem Hinweis.
            stopped = true;
            if (fetches > 1) {
                warnings.add("Kontoauszüge: weiterer Abruf nach " + countText(statements.size()) + " beendet ("
                        + (error == null || error.isBlank() ? "ohne Angabe der Bank" : error.trim())
                        + "). Die übrigen kommen beim nächsten Abruf.");
            }
            return Step.STOP;
        }
        for (GVRKontoauszugEntry entry : entries == null ? List.<GVRKontoauszugEntry>of() : entries) {
            StatementData statement = StatementMapper.statement(entry);
            if (statement == null) {
                String warning = StatementMapper.describe(entry) + " übersprungen: kein PDF.";
                if (!warnings.contains(warning)) {
                    warnings.add(warning);
                }
            } else if (statements.stream().noneMatch(known -> Arrays.equals(known.pdf(), statement.pdf()))) {
                statements.add(statement);
                if (statement.receipt() != null) {
                    receiptsToSend.add(statement.receipt());
                }
            }
        }
        // Nichts Neues mit Quittung: Die Bank hat alles geliefert (oder wiederholt sich).
        return sendNextReceipt();
    }

    /**
     * Ergebnis einer Quittung (HKQTG).
     *
     * @param receipt die gesendete Quittung
     * @param ok      hat die Bank sie angenommen?
     * @param error   Fehlertext für den Hinweis, wenn nicht
     */
    public Step afterReceipt(byte[] receipt, boolean ok, String error) {
        if (!ok) {
            warnings.add("Empfangsquittung nicht angenommen, sie wird beim nächsten Abruf erneut gesendet"
                    + (error == null || error.isBlank() ? "." : ": " + error.trim()));
            receiptsToSend.clear();
            stopped = true;
            return Step.STOP;
        }
        confirmed.add(receipt);
        if (!receiptsToSend.isEmpty()) {
            return sendNextReceipt();
        }
        if (!refetch) {
            stopped = true;
            return Step.STOP;
        }
        if (statements.size() >= MAX_STATEMENTS) {
            warnings.add("Kontoauszüge: nach " + statements.size() + " Auszügen angehalten, weitere kommen beim "
                    + "nächsten Abruf.");
            stopped = true;
            return Step.STOP;
        }
        return Step.FETCH;
    }

    private Step sendNextReceipt() {
        nextReceipt = receiptsToSend.poll();
        stopped = nextReceipt == null;
        return stopped ? Step.STOP : Step.RECEIPT;
    }

    /** Die Quittung, die nach {@link Step#RECEIPT} zu senden ist. */
    public byte[] nextReceipt() {
        return nextReceipt;
    }

    /** Alle gelieferten Auszüge, ohne Duplikate. */
    public List<StatementData> statements() {
        return List.copyOf(statements);
    }

    /** Alle angenommenen Quittungen. */
    public List<byte[]> confirmed() {
        return List.copyOf(confirmed);
    }

    /** Hinweise zum Ablauf. */
    public List<String> warnings() {
        return List.copyOf(warnings);
    }

    /**
     * Hat der Ablauf selbst entschieden aufzuhören? {@code false} nach einem {@code execute()} heißt: hbci4j hat den
     * Dialog vorher beendet (z. B. Fehler beim Auswerten einer Antwort), eine Nachricht der Kette kam nicht zurück.
     */
    public boolean stopped() {
        return stopped;
    }

    /** Anzahl der Abrufe (HKEKA-Nachrichten ohne Folgeseiten). */
    public int fetches() {
        return fetches;
    }

    private static String countText(int count) {
        return count + (count == 1 ? " Auszug" : " Auszügen");
    }
}
