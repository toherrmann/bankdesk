package de.bankdesk.bank.fints;

import de.bankdesk.bank.StatementData;
import de.bankdesk.bank.UserCancelledException;
import lombok.extern.slf4j.Slf4j;

import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Objects;

/**
 * Holt elektronische Kontoauszüge in mehreren Durchgängen derselben Sitzung, bis die Bank keinen neuen mehr liefert.
 * Seit {@link StatementChain} quittiert schon ein Durchgang alle Auszüge im selben Dialog; weitere Durchgänge (je
 * Dialog eine TAN bei der Commerzbank) gibt es nur noch als Rückfallebene, wenn ein Durchgang mit einem nicht
 * quittierten Auszug endet.
 *
 * <p>GEPRÜFT (Commerzbank, HKEKA, 22.12.2026): Die Bank liefert je Anfrage genau einen Auszug, den ältesten noch nicht
 * quittierten, ohne 3040 (hbci4j setzt also nicht selbst fort). Den nächsten gibt sie erst nach der Quittung (HKQTG)
 * heraus. Deshalb sendet jeder Durchgang die Quittungen des vorigen mit und fragt erneut. Der letzte Durchgang
 * quittiert nur noch und findet nichts Neues. hbci4j baut je Durchgang einen eigenen Dialog auf; die Commerzbank
 * verlangt dafür jedes Mal eine photoTAN. GEPRÜFT (Commerzbank, 22.12.2026): Nach der Quittung liefert sie im
 * nächsten Dialog derselben Sitzung den nächsten Auszug (6 Auszüge in 6 Dialogen, 7 TANs); seit
 * {@link StatementChain} nur noch Rückfallebene.
 *
 * <p>Ohne hbci4j, damit die Ablaufregeln ohne Bank testbar sind.
 */
@Slf4j
final class StatementRounds {

    /** Obergrenze, damit eine Bank, die immer wieder etwas Neues liefert, keine Endlosschleife auslöst. */
    static final int MAX_ROUNDS = 24;

    /** Ein Durchgang: Quittungen senden, Auszüge abrufen (eine Bank-Nachricht bzw. ein Dialog). */
    @FunctionalInterface
    interface Round {
        RoundResult run(List<byte[]> receipts) throws Exception;
    }

    /**
     * Ergebnis eines Durchgangs.
     *
     * @param statements gelieferte Auszüge
     * @param confirmed  von der Bank angenommene Quittungen (Teilmenge der gesendeten)
     * @param warnings   Hinweise der Bank
     */
    record RoundResult(List<StatementData> statements, List<byte[]> confirmed, List<String> warnings) {
    }

    /**
     * Ergebnis aller Durchgänge.
     *
     * @param statements alle gelieferten Auszüge, ohne in dieser Sitzung doppelt gelieferte
     * @param confirmed  alle angenommenen Quittungen, auch die der hier gelieferten Auszüge
     * @param warnings   Hinweise der Bank und zum Ablauf
     * @param rounds     Anzahl der Durchgänge (Bank-Dialoge)
     */
    record Outcome(List<StatementData> statements, List<byte[]> confirmed, List<String> warnings, int rounds) {
    }

    private StatementRounds() {
    }

    /**
     * Führt die Durchgänge aus. Ein Fehler im ersten Durchgang wird weitergegeben (PIN-Dialog, Fehlerdialog); ab dem
     * zweiten bleibt das bisher Gelieferte erhalten und der Fehler wird als Hinweis gemeldet.
     *
     * @param pendingReceipts offene Quittungen aus früheren Abrufen, gehen mit dem ersten Durchgang an die Bank
     */
    static Outcome fetchAll(List<byte[]> pendingReceipts, Round round) throws Exception {
        List<StatementData> statements = new ArrayList<>();
        List<byte[]> confirmed = new ArrayList<>();
        List<String> warnings = new ArrayList<>();
        List<byte[]> toSend = List.copyOf(pendingReceipts);
        int rounds = 0;
        while (true) {
            RoundResult result;
            try {
                rounds++;
                result = round.run(toSend);
            } catch (Exception e) {
                if (rounds == 1) {
                    throw e;
                }
                rounds--;
                warnings.add(interrupted(statements.size(), e));
                log.warn("Kontoauszüge: weiterer Abruf nach {} Durchgängen abgebrochen ({}).", rounds,
                        e.getClass().getSimpleName());
                break;
            }
            List<byte[]> roundConfirmed = nullSafe(result.confirmed());
            confirmed.addAll(roundConfirmed);
            warnings.addAll(nullSafe(result.warnings()));

            List<StatementData> fresh = new ArrayList<>();
            for (StatementData statement : nullSafe(result.statements())) {
                if (!containsPdf(statements, statement) && !containsPdf(fresh, statement)) {
                    fresh.add(statement);
                }
            }
            statements.addAll(fresh);

            boolean allConfirmed = toSend.stream().allMatch(sent -> contains(roundConfirmed, sent));
            if (!allConfirmed) {
                // Der Hinweis der Bank steht schon in warnings; die übrigen Quittungen gehen beim nächsten Abruf.
                break;
            }
            // Quittungen, die der Durchgang nicht schon selbst gesendet hat (Kette im Dialog, StatementChain)
            List<byte[]> nextReceipts = fresh.stream().map(StatementData::receipt).filter(Objects::nonNull)
                    .filter(receipt -> !contains(roundConfirmed, receipt)).toList();
            if (nextReceipts.isEmpty()) {
                // Nichts Neues, alles schon quittiert, oder die Bank verlangt keine Quittung.
                break;
            }
            if (rounds >= MAX_ROUNDS) {
                warnings.add("Kontoauszüge: nach " + rounds + " Abrufen angehalten, weitere Auszüge kommen beim "
                        + "nächsten Abruf.");
                break;
            }
            toSend = nextReceipts;
        }
        return new Outcome(statements, confirmed, warnings, rounds);
    }

    /** Nur ein Durchgang, z. B. wenn die Bank keine Quittungen annimmt (kein HKQTG in den UPD). */
    static Outcome single(Round round) throws Exception {
        RoundResult result = round.run(List.of());
        return new Outcome(nullSafe(result.statements()), nullSafe(result.confirmed()), nullSafe(result.warnings()), 1);
    }

    private static String interrupted(int fetched, Exception e) {
        String reason = e instanceof UserCancelledException ? "abgebrochen"
                : e.getMessage() != null && !e.getMessage().isBlank() ? e.getMessage().trim()
                : e.getClass().getSimpleName();
        return "Kontoauszüge: weiterer Abruf nach " + fetched + (fetched == 1 ? " Auszug" : " Auszügen")
                + " beendet (" + reason + "). Die übrigen kommen beim nächsten Abruf.";
    }

    private static boolean contains(List<byte[]> list, byte[] value) {
        return list.stream().anyMatch(known -> Arrays.equals(known, value));
    }

    private static boolean containsPdf(List<StatementData> list, StatementData statement) {
        return list.stream().anyMatch(known -> Arrays.equals(known.pdf(), statement.pdf()));
    }

    private static <T> List<T> nullSafe(List<T> list) {
        return list == null ? List.of() : list;
    }
}
