package de.bankdesk.ui;

import de.bankdesk.service.SyncSummary;

import java.math.BigDecimal;
import java.util.ArrayList;
import java.util.List;

/**
 * Ergebnis eines Kontenrundrufs für die Zusammenfassung ({@link RoundCallDialogController}): je Bank-Zugang
 * Erfolg, Fehler oder Abbruch, bei Erfolg die Ergebnisse je Konto.
 */
record RoundCallReport(List<AccessOutcome> outcomes) {

    RoundCallReport {
        outcomes = List.copyOf(outcomes);
    }

    enum Status { SUCCESS, FAILED, CANCELLED }

    /**
     * Ergebnis eines Bank-Zugangs.
     *
     * @param summary bei Erfolg das Ergebnis des Abrufs, sonst {@code null}
     * @param error   bei Fehler die Meldung, sonst {@code null}
     */
    record AccessOutcome(String accessName, Status status, SyncSummary summary, String error) {

        static AccessOutcome success(String accessName, SyncSummary summary) {
            return new AccessOutcome(accessName, Status.SUCCESS, summary, null);
        }

        static AccessOutcome failed(String accessName, String error) {
            return new AccessOutcome(accessName, Status.FAILED, null, error);
        }

        static AccessOutcome cancelled(String accessName) {
            return new AccessOutcome(accessName, Status.CANCELLED, null, null);
        }
    }

    /**
     * Eine Zeile der Tabelle: ein Konto oder – bei Fehler, Abbruch oder ohne Konten – der Zugang allein.
     *
     * @param balance Saldo oder {@code null}
     * @param problem Fehler oder Abbruch (hervorgehoben)
     */
    record Row(String access, String account, BigDecimal balance, String currency,
               String newBookings, String result, boolean problem) {
    }

    int succeeded() {
        return (int) outcomes.stream().filter(o -> o.status() == Status.SUCCESS).count();
    }

    int accounts() {
        return successful().mapToInt(SyncSummary::accounts).sum();
    }

    int newBookings() {
        return successful().mapToInt(SyncSummary::newBookings).sum();
    }

    /** {@code true}, wenn ein Zugang fehlschlug, abgebrochen wurde oder es Hinweise gibt. */
    boolean hasProblems() {
        return outcomes.stream().anyMatch(o -> o.status() != Status.SUCCESS) || !messages().isEmpty();
    }

    /** Zusammenfassung in einem Satz, z. B. „2 von 3 Bank-Zugängen abgerufen: 4 Konten, 7 neue Umsätze.“ */
    String headline() {
        int accounts = accounts();
        int newBookings = newBookings();
        return succeeded() + " von " + outcomes.size()
                + (outcomes.size() == 1 ? " Bank-Zugang abgerufen: " : " Bank-Zugängen abgerufen: ")
                + (accounts == 1 ? "1 Konto, " : accounts + " Konten, ")
                + (newBookings == 1 ? "1 neuer Umsatz." : newBookings + " neue Umsätze.");
    }

    List<Row> rows() {
        List<Row> rows = new ArrayList<>();
        for (AccessOutcome outcome : outcomes) {
            switch (outcome.status()) {
                case FAILED -> rows.add(new Row(outcome.accessName(), null, null, null, null,
                        "Fehlgeschlagen", true));
                case CANCELLED -> rows.add(new Row(outcome.accessName(), null, null, null, null,
                        "Abgebrochen", true));
                case SUCCESS -> {
                    List<SyncSummary.AccountResult> results = outcome.summary().accountResults();
                    if (results.isEmpty()) {
                        rows.add(new Row(outcome.accessName(), null, null, null, null, "Keine Konten", false));
                    }
                    for (SyncSummary.AccountResult result : results) {
                        rows.add(new Row(outcome.accessName(), result.name(), result.balance(), result.currency(),
                                result.newBookings() == null ? null : result.newBookings().toString(),
                                result(result), false));
                    }
                }
            }
        }
        return rows;
    }

    /** Fehlermeldungen und Hinweise der Bank, jeweils mit dem Namen des Zugangs. */
    List<String> messages() {
        List<String> messages = new ArrayList<>();
        for (AccessOutcome outcome : outcomes) {
            String prefix = "„" + outcome.accessName() + "“: ";
            switch (outcome.status()) {
                case FAILED -> messages.add(prefix + "fehlgeschlagen – "
                        + (outcome.error() == null || outcome.error().isBlank() ? "Unbekannter Fehler." : outcome.error()));
                case CANCELLED -> messages.add(prefix + "abgebrochen");
                case SUCCESS -> outcome.summary().warnings().forEach(w -> messages.add(prefix + w));
            }
        }
        return messages;
    }

    private static String result(SyncSummary.AccountResult result) {
        List<String> parts = new ArrayList<>();
        parts.add(result.newAccount() ? "Neues Konto" : "Abgerufen");
        if (result.depot()) {
            parts.add("Depot");
            if (result.newBookings() != null && result.newBookings() > 0) {
                parts.add(result.newBookings() == 1 ? "1 Wertpapierumsatz"
                        : result.newBookings() + " Wertpapierumsätze");
            }
        }
        if (result.pendingBookings() > 0) {
            parts.add(result.pendingBookings() == 1 ? "1 Vormerkung" : result.pendingBookings() + " Vormerkungen");
        }
        if (result.balance() == null) {
            parts.add("kein Saldo");
        }
        return String.join(", ", parts);
    }

    private java.util.stream.Stream<SyncSummary> successful() {
        return outcomes.stream().filter(o -> o.status() == Status.SUCCESS).map(AccessOutcome::summary);
    }
}
