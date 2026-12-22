package de.bankdesk.ui;

import de.bankdesk.service.AccessFetchOutcome;

import java.util.ArrayList;
import java.util.List;
import java.util.function.Function;

/**
 * Zusammenfassung von „Alle abrufen“ (Kontoauszüge, Daueraufträge): je Zugang eine Zeile, darunter je Konto das
 * Ergebnis oder der Fehler. Ohne JavaFX, damit die Texte testbar sind.
 *
 * @param text     Meldung für Statusleiste oder Dialog
 * @param errors   ist ein Zugang oder ein Konto gescheitert (dann als Dialog, damit es nicht übersehen wird)?
 * @param warnings gibt es Hinweise der Banken oder zur PIN?
 */
record FetchAllReport(String text, boolean errors, boolean warnings) {

    /**
     * Ergebnis eines Zugangs.
     *
     * @param outcome nur bei {@link BankActions.Result#SUCCESS}
     * @param error   Fehlermeldung bei {@link BankActions.Result#FAILED}
     */
    record AccessStep<T>(String accessName, BankActions.Result result, String error, AccessFetchOutcome<T> outcome) {
    }

    /**
     * @param describe  Ergebnis eines Kontos als Satz, z. B. „2 neue Kontoauszüge archiviert.“
     * @param notes     Hinweise der Bank zu einem Konto
     * @param total     Gesamtsatz über alle erfolgreichen Konten, z. B. „5 neue Kontoauszüge.“
     */
    static <T> FetchAllReport of(List<AccessStep<T>> steps, Function<T, String> describe,
                                 Function<T, List<String>> notes, Function<List<T>, String> total) {
        StringBuilder details = new StringBuilder();
        List<T> successful = new ArrayList<>();
        boolean errors = false;
        boolean warnings = false;
        int accounts = 0;
        for (AccessStep<T> step : steps) {
            if (step.result() != BankActions.Result.SUCCESS) {
                errors |= step.result() == BankActions.Result.FAILED;
                details.append('\n').append(step.accessName()).append(": ")
                        .append(step.result() == BankActions.Result.CANCELLED ? "abgebrochen."
                                : "Fehler – " + (step.error() == null ? "unbekannt." : step.error()));
                continue;
            }
            if (step.outcome() == null || step.outcome().accounts().isEmpty()) {
                continue;
            }
            details.append('\n').append(step.accessName());
            for (AccessFetchOutcome.AccountResult<T> account : step.outcome().accounts()) {
                accounts++;
                details.append("\n  • ").append(account.account().displayName()).append(": ");
                if (account.error() != null) {
                    errors = true;
                    details.append("Fehler – ").append(account.error());
                    continue;
                }
                successful.add(account.outcome());
                details.append(describe.apply(account.outcome()));
                for (String note : notes.apply(account.outcome())) {
                    warnings = true;
                    details.append("\n      ").append(note);
                }
            }
            if (step.outcome().pinWarning() != null) {
                warnings = true;
                details.append("\n  ").append(step.outcome().pinWarning());
            }
        }
        String headline = accounts == 0 && !errors && steps.stream().allMatch(s -> s.result() == BankActions.Result.SUCCESS)
                ? "Kein Konto zum Abrufen."
                : (accounts == 1 ? "1 Konto" : accounts + " Konten") + " abgerufen. " + total.apply(successful);
        return new FetchAllReport(headline + (details.isEmpty() ? "" : "\n" + details), errors, warnings);
    }
}
