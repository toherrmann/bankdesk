package de.bankdesk.bank.fints;

import de.bankdesk.bank.StatementData;
import de.bankdesk.bank.UserCancelledException;
import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.time.LocalDate;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class StatementRoundsTest {

    private static byte[] bytes(String text) {
        return text.getBytes(StandardCharsets.ISO_8859_1);
    }

    private static StatementData statement(int number, boolean receipt) {
        LocalDate start = LocalDate.of(2026, number, 1);
        return new StatementData(2026, number, start, start.withDayOfMonth(start.lengthOfMonth()), null,
                null, bytes("%PDF- Auszug " + number), receipt ? bytes("Q" + number) : null);
    }

    /**
     * Bank wie die Commerzbank: je Anfrage der älteste nicht quittierte Auszug; quittierte sind erledigt. Merkt sich
     * die je Durchgang gesendeten Quittungen.
     */
    private static final class OneAtATimeBank implements StatementRounds.Round {
        final List<StatementData> open = new ArrayList<>();
        final List<List<byte[]>> sent = new ArrayList<>();

        OneAtATimeBank(int... numbers) {
            for (int number : numbers) {
                open.add(statement(number, true));
            }
        }

        @Override
        public StatementRounds.RoundResult run(List<byte[]> receipts) {
            sent.add(receipts);
            List<byte[]> confirmed = new ArrayList<>();
            for (byte[] receipt : receipts) {
                if (open.removeIf(s -> Arrays.equals(s.receipt(), receipt))) {
                    confirmed.add(receipt);
                }
            }
            return new StatementRounds.RoundResult(open.isEmpty() ? List.of() : List.of(open.getFirst()), confirmed,
                    List.of());
        }
    }

    @Test
    void holtAlleOffenenAuszuegeEinzelnUndQuittiertJeden() throws Exception {
        OneAtATimeBank bank = new OneAtATimeBank(9, 10, 11);

        StatementRounds.Outcome outcome = StatementRounds.fetchAll(List.of(), bank);

        assertThat(outcome.statements()).extracting(StatementData::number).containsExactly(9, 10, 11);
        assertThat(outcome.rounds()).isEqualTo(4);
        assertThat(outcome.confirmed()).containsExactly(bytes("Q9"), bytes("Q10"), bytes("Q11"));
        assertThat(bank.sent).hasSize(4);
        assertThat(bank.sent.getFirst()).isEmpty();
        assertThat(bank.sent.get(3)).containsExactly(bytes("Q11"));
        assertThat(outcome.warnings()).isEmpty();
    }

    @Test
    void offeneQuittungGehtMitDemErstenDurchgang() throws Exception {
        OneAtATimeBank bank = new OneAtATimeBank(8, 9);

        StatementRounds.Outcome outcome = StatementRounds.fetchAll(List.of(bytes("Q8")), bank);

        assertThat(bank.sent.getFirst()).containsExactly(bytes("Q8"));
        assertThat(outcome.statements()).extracting(StatementData::number).containsExactly(9);
        assertThat(outcome.confirmed()).containsExactly(bytes("Q8"), bytes("Q9"));
        assertThat(outcome.rounds()).isEqualTo(2);
    }

    @Test
    void ketteImDialogQuittiertSelbstKeinZweiterDurchgang() throws Exception {
        List<List<byte[]>> sent = new ArrayList<>();
        StatementRounds.Outcome outcome = StatementRounds.fetchAll(List.of(bytes("Q8")), receipts -> {
            sent.add(receipts);
            // Wie StatementChain: Auszüge 9 und 10 geliefert und im selben Dialog quittiert, dazu die offene Q8
            return new StatementRounds.RoundResult(List.of(statement(9, true), statement(10, true)),
                    List.of(bytes("Q8"), bytes("Q9"), bytes("Q10")), List.of());
        });

        assertThat(sent).hasSize(1);
        assertThat(outcome.rounds()).isEqualTo(1);
        assertThat(outcome.statements()).hasSize(2);
    }

    @Test
    void ketteUnterbrochenZweiterDurchgangQuittiertDenRest() throws Exception {
        List<List<byte[]>> sent = new ArrayList<>();
        StatementRounds.Outcome outcome = StatementRounds.fetchAll(List.of(), receipts -> {
            sent.add(receipts);
            return sent.size() == 1
                    // Auszug 9 quittiert, Auszug 10 geliefert, dann brach der Dialog ab
                    ? new StatementRounds.RoundResult(List.of(statement(9, true), statement(10, true)),
                    List.of(bytes("Q9")), List.of())
                    : new StatementRounds.RoundResult(List.of(), receipts, List.of());
        });

        assertThat(sent).hasSize(2);
        assertThat(sent.get(1)).containsExactly(bytes("Q10"));
        assertThat(outcome.confirmed()).containsExactly(bytes("Q9"), bytes("Q10"));
    }

    @Test
    void ohneNeueAuszuegeEinDurchgang() throws Exception {
        OneAtATimeBank bank = new OneAtATimeBank();

        StatementRounds.Outcome outcome = StatementRounds.fetchAll(List.of(), bank);

        assertThat(outcome.statements()).isEmpty();
        assertThat(outcome.rounds()).isEqualTo(1);
    }

    @Test
    void bankOhneQuittungLiefertAllesInEinemDurchgang() throws Exception {
        List<List<byte[]>> sent = new ArrayList<>();
        StatementRounds.Outcome outcome = StatementRounds.fetchAll(List.of(), receipts -> {
            sent.add(receipts);
            return new StatementRounds.RoundResult(List.of(statement(10, false), statement(11, false)), List.of(),
                    List.of());
        });

        assertThat(outcome.statements()).hasSize(2);
        assertThat(sent).hasSize(1);
    }

    @Test
    void abgelehnteQuittungBeendetDieSchleife() throws Exception {
        List<List<byte[]>> sent = new ArrayList<>();
        StatementRounds.Outcome outcome = StatementRounds.fetchAll(List.of(), receipts -> {
            sent.add(receipts);
            // Nimmt keine Quittung an und liefert jedes Mal wieder Auszug 10 bzw. beim zweiten Mal 11
            return new StatementRounds.RoundResult(List.of(statement(10 + sent.size() - 1, true)), List.of(),
                    receipts.isEmpty() ? List.of() : List.of("Quittung abgelehnt"));
        });

        assertThat(sent).hasSize(2);
        assertThat(outcome.statements()).extracting(StatementData::number).containsExactly(10, 11);
        assertThat(outcome.confirmed()).isEmpty();
        assertThat(outcome.warnings()).containsExactly("Quittung abgelehnt");
    }

    @Test
    void wiederholterAuszugBeendetDieSchleife() throws Exception {
        List<List<byte[]>> sent = new ArrayList<>();
        StatementRounds.Outcome outcome = StatementRounds.fetchAll(List.of(), receipts -> {
            sent.add(receipts);
            // Nimmt die Quittung an, liefert aber denselben Auszug erneut
            return new StatementRounds.RoundResult(List.of(statement(10, true)), receipts, List.of());
        });

        assertThat(sent).hasSize(2);
        assertThat(outcome.statements()).singleElement().extracting(StatementData::number).isEqualTo(10);
        assertThat(outcome.confirmed()).containsExactly(bytes("Q10"));
    }

    @Test
    void abbruchSpaeterBehaeltDasBisherGelieferte() throws Exception {
        OneAtATimeBank bank = new OneAtATimeBank(9, 10, 11);
        StatementRounds.Outcome outcome = StatementRounds.fetchAll(List.of(), receipts -> {
            if (bank.sent.size() == 2) {
                throw new UserCancelledException();
            }
            return bank.run(receipts);
        });

        assertThat(outcome.statements()).extracting(StatementData::number).containsExactly(9, 10);
        assertThat(outcome.confirmed()).containsExactly(bytes("Q9"));
        assertThat(outcome.rounds()).isEqualTo(2);
        assertThat(outcome.warnings()).singleElement().asString()
                .contains("nach 2 Auszügen").contains("abgebrochen").contains("nächsten Abruf");
    }

    @Test
    void fehlerImErstenDurchgangWirdWeitergegeben() {
        assertThatThrownBy(() -> StatementRounds.fetchAll(List.of(), receipts -> {
            throw new IllegalStateException("Bank nicht erreichbar");
        })).isInstanceOf(IllegalStateException.class).hasMessage("Bank nicht erreichbar");
    }

    @Test
    void obergrenzeHaeltAn() throws Exception {
        int[] counter = {0};
        StatementRounds.Outcome outcome = StatementRounds.fetchAll(List.of(), receipts -> {
            counter[0]++;
            StatementData next = new StatementData(2026, counter[0], null, null, null, null,
                    bytes("%PDF- " + counter[0]), bytes("Q" + counter[0]));
            return new StatementRounds.RoundResult(List.of(next), receipts, List.of());
        });

        assertThat(outcome.rounds()).isEqualTo(StatementRounds.MAX_ROUNDS);
        assertThat(outcome.statements()).hasSize(StatementRounds.MAX_ROUNDS);
        assertThat(outcome.warnings()).singleElement().asString().contains("nächsten Abruf");
    }

    @Test
    void einzelnerDurchgangOhneQuittungen() throws Exception {
        List<List<byte[]>> sent = new ArrayList<>();
        StatementRounds.Outcome outcome = StatementRounds.single(receipts -> {
            sent.add(receipts);
            return new StatementRounds.RoundResult(List.of(statement(10, true)), List.of(), List.of());
        });

        assertThat(sent).containsExactly(List.of());
        assertThat(outcome.statements()).hasSize(1);
        assertThat(outcome.rounds()).isEqualTo(1);
    }
}
